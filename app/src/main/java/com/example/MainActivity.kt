package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.di.AppContainer
import com.example.ui.CampusApp
import com.example.ui.CampusViewModel
import com.example.ui.theme.CampusRoomsTheme

class MainActivity : ComponentActivity() {

    private val appContainer by lazy { AppContainer(applicationContext) }

    private val viewModel: CampusViewModel by viewModels {
        CampusViewModel.factory(appContainer.repository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CampusRoomsTheme {
                CampusApp(viewModel = viewModel)
            }
        }
    }
}
