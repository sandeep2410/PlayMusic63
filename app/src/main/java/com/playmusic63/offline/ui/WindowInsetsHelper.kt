package com.playmusic63.offline.ui

import android.app.Activity
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Ensures app toolbars, artwork, mini-player, and transport controls NEVER merge with
 * the system status/notification bar, camera cutout, or gesture navigation bar on
 * Android 7 through Android 15/16 (both portrait and landscape).
 */
object WindowInsetsHelper {

    fun useLightSystemBarIcons(activity: Activity, lightIcons: Boolean = false) {
        WindowInsetsControllerCompat(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = lightIcons
            isAppearanceLightNavigationBars = lightIcons
        }
    }

    /**
     * Applies top system-bar/cutout inset padding to [topView] and bottom inset padding to [bottomView].
     * Original padding is captured once so repeated inset dispatches never stack extra space.
     */
    fun applySystemBarPadding(
        root: View,
        topView: View? = null,
        bottomView: View? = null,
        applyHorizontalOnRoot: Boolean = true,
        applyHorizontalOnChildren: Boolean = false
    ) {
        val topBase = topView?.let { intArrayOf(it.paddingLeft, it.paddingTop, it.paddingRight, it.paddingBottom) }
        val botBase = bottomView?.let { intArrayOf(it.paddingLeft, it.paddingTop, it.paddingRight, it.paddingBottom) }
        val rootBase = intArrayOf(root.paddingLeft, root.paddingTop, root.paddingRight, root.paddingBottom)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            if (applyHorizontalOnRoot) {
                root.setPadding(
                    rootBase[0] + bars.left,
                    rootBase[1],
                    rootBase[2] + bars.right,
                    rootBase[3]
                )
            }
            topView?.let { v ->
                val b = topBase!!
                v.setPadding(
                    b[0] + (if (applyHorizontalOnChildren) bars.left else 0),
                    b[1] + bars.top,
                    b[2] + (if (applyHorizontalOnChildren) bars.right else 0),
                    b[3]
                )
            }
            bottomView?.let { v ->
                val b = botBase!!
                v.setPadding(
                    b[0] + (if (applyHorizontalOnChildren) bars.left else 0),
                    b[1],
                    b[2] + (if (applyHorizontalOnChildren) bars.right else 0),
                    b[3] + bars.bottom
                )
            }
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    fun applyTopInset(view: View) {
        val base = intArrayOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(base[0], base[1] + bars.top, base[2], base[3])
            insets
        }
        ViewCompat.requestApplyInsets(view)
    }
}
