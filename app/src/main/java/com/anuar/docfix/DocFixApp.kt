package com.anuar.docfix

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import org.opencv.android.OpenCVLoader

class DocFixApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        com.anuar.docfix.data.Stats.init(applicationContext)
        try {
            OpenCVLoader.initLocal()
        } catch (_: Throwable) {
        }
    }
}
