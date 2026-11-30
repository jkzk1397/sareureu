package com.capstone.pause.core.intervention.overlay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** 상단바 타이머 알림의 '다시 띄우기' 버튼: 숨긴 버블을 이 세션에서 다시 보인다(앱 안에서만 보내는 방송). */
@AndroidEntryPoint
class BubbleTimerReceiver : BroadcastReceiver() {
    @Inject lateinit var overlay: OverlayController

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_SHOW_BUBBLE) overlay.restoreBubble()
    }

    /** 방송 이름. */
    companion object {
        /** 버블 다시 띄우기. */
        const val ACTION_SHOW_BUBBLE = "com.capstone.pause.intervention.SHOW_BUBBLE"
    }
}
