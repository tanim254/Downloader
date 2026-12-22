package com.taslim.videodownloader

import android.app.Application
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            YoutubeDL.getInstance().init(this)
            FFmpeg.getInstance().init(this)
        } catch (e: Exception) {
            initError = e.message ?: e.toString()
            Log.e("VideoDownloader", "init failed", e)
        }
    }

    companion object {
        var initError: String? = null
    }
}
