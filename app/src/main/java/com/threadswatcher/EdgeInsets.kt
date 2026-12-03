package com.threadswatcher

import android.os.Build
import android.view.View
import android.view.WindowInsets

/** Pads a root view so content stays clear of the status/navigation bars and keyboard (edge-to-edge on Android 15+). */
object EdgeInsets {
    fun apply(v: View) {
        val l = v.paddingLeft
        val t = v.paddingTop
        val r = v.paddingRight
        val b = v.paddingBottom
        v.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                view.setPadding(l + i.left, t + i.top, r + i.right, b + i.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(
                    l + insets.systemWindowInsetLeft, t + insets.systemWindowInsetTop,
                    r + insets.systemWindowInsetRight, b + insets.systemWindowInsetBottom,
                )
            }
            insets
        }
        v.requestApplyInsets()
    }
}
