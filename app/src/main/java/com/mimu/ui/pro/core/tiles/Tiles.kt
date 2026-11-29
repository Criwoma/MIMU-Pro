package com.mimu.ui.pro.core.tiles

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.EyeCare

/**
 * 快捷设置磁贴（下拉通知栏里的那一排按钮）。
 *
 * ★ 为什么从「注入设置页」换成磁贴：
 *   往系统设置的 RecyclerView 父容器插 View 这条路不稳 —— 高度会被压成一行、
 *   卡片不跟列表滚动，最糟的一次直接让整页变空白（LSPosed 抛 NPE，
 *   设置进程初始化中断）。ROM 的列表实现是私有的，跟它死磕不划算。
 *
 *   磁贴是 Android 7.0 起的公开 API，App 自己注册 Service 就行：
 *   使用者在「快捷设置 → 编辑」里把这三个拖出来即可，样式由系统统一绘制，
 *   不存在适配问题，也不依赖 LSPosed / root。
 */

/** 打开 MIMU Pro 主页。 */
class MimuTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.state = Tile.STATE_INACTIVE
        qsTile?.label = "MIMU Pro"
    }

    override fun onClick() {
        super.onClick()
        @Suppress("DEPRECATION")
        startActivityAndCollapse(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

/** 护眼模式开关（磁贴状态实时反映开/关）。 */
class EyeCareTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val next = !EyeCare.isOn(this)
        EyeCare.set(this, next)
        syncTile()
    }

    private fun syncTile() {
        val on = EyeCare.isOn(this)
        qsTile?.apply {
            state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = "护眼"
            contentDescription = if (on) "护眼模式已开启" else "护眼模式已关闭"
        }
    }
}

/** 直接打开投屏页。 */
class CastTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "投屏"
        }
    }

    override fun onClick() {
        super.onClick()
        @Suppress("DEPRECATION")
        startActivityAndCollapse(
            Intent(this, MainActivity::class.java)
                .putExtra("route", "cast")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
