package local.tingyu.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import local.tingyu.player.ui.*

@UnstableApi
class MainActivity : ComponentActivity() {
    val model by lazy { ViewModelProvider(this)[HomeViewModel::class.java] }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppNavigation(model) }
    }

    override fun onStart() {
        super.onStart()
        model.connection.connect()
        model.refresh(manual = false)
    }

    override fun onStop() {
        model.connection.disconnect()
        super.onStop()
    }
}
