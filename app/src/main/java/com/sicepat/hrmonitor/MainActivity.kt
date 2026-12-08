package com.sicepat.hrmonitor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.sicepat.hrmonitor.data.HrViewModel
import com.sicepat.hrmonitor.ui.App
import com.sicepat.hrmonitor.ui.HrTheme

class MainActivity : ComponentActivity() {
    private val vm: HrViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { HrTheme { App(vm) } }
    }
}
