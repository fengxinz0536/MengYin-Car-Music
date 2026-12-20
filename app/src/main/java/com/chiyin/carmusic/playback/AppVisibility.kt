package com.chiyin.carmusic.playback

/** 标记梦音界面是否在前台，供悬浮歌词在应用内自动隐藏、返回桌面/导航时自动显示。 */
object AppVisibility {
    @Volatile
    var isAppVisible: Boolean = false
}
