package com.bykite.fieldlens

import android.app.Application
import android.util.Log
import com.pico.spatial.ui.foundation.dsl.launch

class FieldLensApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Log.e("FieldLens", "FieldLensApplication onCreate: booting PICO Spatial app")
        launch(::mainApp)
    }
}
