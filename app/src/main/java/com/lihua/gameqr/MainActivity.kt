package com.lihua.gameqr

import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.lihua.gameqr.core.Game
import com.lihua.gameqr.data.ApiConfig
import com.lihua.gameqr.data.GameRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private val repository = GameRepository()
    private lateinit var searchInput: EditText
    private lateinit var mastheadCountView: TextView
    private lateinit var gameListView: ListView
    private lateinit var pageInfoView: TextView
    private lateinit var prevButton: Button
    private lateinit var nextButton: Button
    private lateinit var gameAdapter: GameAdapter
    private var games: List<Game> = emptyList()
    private var filteredGames: List<Game> = emptyList()
    private var pageIndex = 0
    private var entrancePlayed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        mastheadCountView = findViewById(R.id.mastheadCountView)
        searchInput = findViewById(R.id.searchInput)
        gameListView = findViewById(R.id.gameListView)
        pageInfoView = findViewById(R.id.pageInfoView)
        prevButton = findViewById(R.id.prevButton)
        nextButton = findViewById(R.id.nextButton)

        gameAdapter = GameAdapter(emptyList(), 0) { game ->
            startActivity(QrCodeActivity.intent(this, game))
        }
        gameListView.adapter = gameAdapter
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                pageIndex = 0
                applyFilter()
            }
        })

        prevButton.setOnClickListener {
            if (pageIndex > 0) {
                pageIndex--
                applyFilter()
                gameListView.setSelection(0)
            }
        }
        nextButton.setOnClickListener {
            val totalPages = totalPages()
            if (pageIndex < totalPages - 1) {
                pageIndex++
                applyFilter()
                gameListView.setSelection(0)
            }
        }
        findViewById<Button>(R.id.updateButton).setOnClickListener {
            updateGameList(showToast = true)
        }

        RiskNoticeDialog.show(this) { startLoading() }
    }

    private fun startLoading() {
        playEntrance()
        val cached = repository.loadCachedGames(this)
        val initial = cached ?: repository.loadBundledGames(this)
        showGames(initial)
        updateGameList()
    }

    /** 一次编排好的入场序列：刊头 → 检索 → 目录，组间隔 80ms。 */
    private fun playEntrance() {
        if (entrancePlayed) return
        entrancePlayed = true
        val scale = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        if (scale == 0f) return
        val groups = listOf(
            findViewById<View>(R.id.masthead),
            findViewById<View>(R.id.searchRow),
            findViewById<View>(R.id.columnHeaderRow),
            gameListView,
        )
        val ease = PathInterpolator(0.16f, 1f, 0.3f, 1f)
        groups.forEachIndexed { index, view ->
            view.alpha = 0f
            view.translationY = 18f
            view.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(index * 80L)
                .setDuration(320L)
                .setInterpolator(ease)
                .start()
        }
    }

    private fun showGames(list: List<Game>) {
        games = list
        applyFilter()
        // 刊头水印的目录总数随数据源变化，避免写死数字
        mastheadCountView.text = list.size.toString()
    }

    private fun totalPages(): Int = maxOf(1, (filteredGames.size + PAGE_SIZE - 1) / PAGE_SIZE)

    private fun applyFilter() {
        val keyword = searchInput.text.toString().trim()
        filteredGames = if (keyword.isEmpty()) {
            games
        } else {
            games.filter { it.name.contains(keyword, true) || it.bundleid.contains(keyword, true) }
        }
        val totalPages = totalPages()
        pageIndex = pageIndex.coerceIn(0, totalPages - 1)
        val from = pageIndex * PAGE_SIZE
        val to = minOf(from + PAGE_SIZE, filteredGames.size)
        gameAdapter.submit(filteredGames.subList(from, to), from)

        pageInfoView.text = "%02d / %02d".format(pageIndex + 1, totalPages)
        val canPrev = pageIndex > 0
        val canNext = pageIndex < totalPages - 1
        prevButton.isEnabled = canPrev
        nextButton.isEnabled = canNext
        prevButton.setTextColor(
            ContextCompat.getColor(this, if (canPrev) R.color.c_accent else R.color.c_faint),
        )
        nextButton.setTextColor(
            ContextCompat.getColor(this, if (canNext) R.color.c_accent else R.color.c_faint),
        )
    }

    private fun updateGameList(showToast: Boolean = false) {
        lifecycleScope.launch {
            if (showToast) toast("正在更新列表...")
            val result = withContext(Dispatchers.IO) {
                runCatching { repository.fetchGamesFromUrl(ApiConfig.UPDATE_LIST_URL) }
            }
            val list = result.getOrNull()
            if (list.isNullOrEmpty()) {
                if (showToast) toast("更新失败，已保留本地列表")
                return@launch
            }
            withContext(Dispatchers.IO) { repository.saveGames(this@MainActivity, list) }
            showGames(list)
            if (showToast) toast("已更新 ${list.size} 条")
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private class GameAdapter(
        private var items: List<Game>,
        private var offset: Int,
        private val onClick: (Game) -> Unit,
    ) : BaseAdapter() {

        fun submit(newItems: List<Game>, newOffset: Int) {
            items = newItems
            offset = newOffset
            notifyDataSetChanged()
        }

        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Game = items[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: LayoutInflater.from(parent.context).inflate(R.layout.item_game, parent, false)
            val game = items[position]
            view.findViewById<TextView>(R.id.indexView).text = "%03d".format(offset + position + 1)
            view.findViewById<TextView>(R.id.nameView).text = game.name
            view.setOnClickListener { onClick(game) }
            return view
        }
    }

    companion object {
        private const val PAGE_SIZE = 20
    }
}
