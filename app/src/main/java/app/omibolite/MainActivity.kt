package app.omibolite

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.omibolite.ui.OmiboApp
import app.omibolite.ui.theme.OmiboLiteTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OmiboLiteTheme {
                OmiboApp()
            }
        }
    }
}
