package com.lihua.gameqr

import android.app.Activity
import android.view.LayoutInflater
import android.widget.CheckBox
import androidx.appcompat.app.AlertDialog

/** 每次启动的风险确认弹窗：主动勾选后方可继续，拒绝则直接退出。 */
object RiskNoticeDialog {
    fun show(activity: Activity, onAgreed: () -> Unit) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_risk_notice, null)
        val checkBox = view.findViewById<CheckBox>(R.id.agreeCheckBox)
        checkBox.isChecked = false

        val dialog = AlertDialog.Builder(activity, R.style.DialogEditorial)
            .setView(view)
            .setCancelable(false)
            .setNegativeButton("不同意并退出", null)
            .setPositiveButton("同意并继续", null)
            .create()

        dialog.setOnShowListener {
            val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val negative = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            positive.isEnabled = false
            checkBox.setOnCheckedChangeListener { _, checked -> positive.isEnabled = checked }
            positive.setOnClickListener {
                dialog.dismiss()
                onAgreed()
            }
            negative.setOnClickListener {
                dialog.dismiss()
                activity.finish()
            }
        }
        dialog.show()
    }
}
