package com.nearwipe.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.nearwipe.app.ui.HomeScreen
import com.nearwipe.app.ui.MainViewModel
import com.nearwipe.app.ui.PermissionsGate
import com.nearwipe.app.ui.UiStrings
import com.nearwipe.app.ui.theme.NearWipeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        UiStrings.load(this)
        val viewModel = MainViewModel(application)

        setContent {
            NearWipeTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    PermissionsGate {
                        HomeScreen(viewModel)
                    }
                }
            }
        }
    }
}
