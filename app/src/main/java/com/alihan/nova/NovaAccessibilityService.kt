package com.alihan.nova

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Sadece iki iş yapar:
 *  1) Klavye açıksa nerede olduğunu söyler (Nova üstüne zıplasın diye)
 *  2) O an açık olan yazı kutusuna metin yazar
 * Mesaj okumaz, hiçbir şey göndermez.
 */
class NovaAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile var instance: NovaAccessibilityService? = null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    /** Klavyenin ekrandaki üst kenarı (px); klavye kapalıysa null */
    fun keyboardTop(): Int? {
        return try {
            val r = Rect()
            for (w in windows) {
                if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    w.getBoundsInScreen(r)
                    if (r.height() > 0) return r.top
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    /** Odaktaki yazı kutusu */
    fun focusedInput(): AccessibilityNodeInfo? {
        return try {
            val node = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (node != null && node.isEditable) node else null
        } catch (_: Throwable) {
            null
        }
    }

    /** Kutuda zaten yazılı olan metin (ipucu yazısı hariç) */
    fun existingText(node: AccessibilityNodeInfo): String {
        if (Build.VERSION.SDK_INT >= 26 && node.isShowingHintText) return ""
        val t = node.text?.toString() ?: return ""
        // Bazı uygulamalar (WhatsApp gibi) gri ipucu yazısını gerçek metin gibi bildiriyor
        if (Build.VERSION.SDK_INT >= 26) {
            val hint = node.hintText?.toString()
            if (!hint.isNullOrBlank() && t.trim() == hint.trim()) return ""
        }
        val known = setOf(
            "mesaj", "mesaj yazın", "mesaj yaz", "bir mesaj yazın", "message", "type a message",
            "ileti", "metin mesajı", "sohbet", "yorum ekle", "ara"
        )
        if (t.trim().lowercase(java.util.Locale("tr", "TR")) in known) return ""
        return t
    }

    fun setText(node: AccessibilityNodeInfo, value: String): Boolean {
        return try {
            val args = Bundle()
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
            val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            val sel = Bundle()
            sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, value.length)
            sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, value.length)
            node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel)
            ok
        } catch (_: Throwable) {
            false
        }
    }
}
