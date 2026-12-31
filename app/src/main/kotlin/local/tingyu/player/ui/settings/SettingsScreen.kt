@file:Suppress("UnsafeOptInUsageError")
package local.tingyu.player.ui.settings

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import local.tingyu.player.db.*
import local.tingyu.player.library.*
import local.tingyu.player.playback.*
import local.tingyu.player.ui.*


@Composable
fun SettingsScreen(model: HomeViewModel, home: HomeState, grant: () -> Unit, back: () -> Unit) {
    Column {
        Top("设置", back)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("音乐扫描", fontWeight = FontWeight.Bold, fontSize = 22.sp)
            ScanSettings(model, home, grant)
            HorizontalDivider()
            PlaybackSettings(model)
            HorizontalDivider()
            LyricsSettings(model)
            DesktopLyricsSettings(model)
            HorizontalDivider()
            AppearanceSettings(model)
            HorizontalDivider()
            CacheSettings(model)
            BackupScreen(model)
        }
    }
}
