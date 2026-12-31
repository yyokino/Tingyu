package local.tingyu.player.ui.player

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import local.tingyu.player.comments.*
import local.tingyu.player.ui.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val commentDate = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

@Composable
internal fun CommentRow(row: SongComment) {
    var expanded by rememberSaveable(row.id,row.text) { mutableStateOf(false) }
    var truncated by remember(row.id,row.text) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp),horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer)
            .clearAndSetSemantics {},
            contentAlignment = Alignment.Center) {
            CommentImage(row.avatar) {
                Text(row.author.firstOrNull { it.isLetterOrDigit() }?.toString() ?: "听",
                    color = Blue,fontSize = 15.sp,fontWeight = FontWeight.SemiBold,maxLines = 1)
            }
        }
        Column(Modifier.weight(1f)) {
            Line(row.author)
            if (row.timeMs > 0) {
                val date = remember(row.timeMs) {
                    commentDate.format(Instant.ofEpochMilli(row.timeMs).atZone(ZoneId.systemDefault()))
                }
                Text(date,color = Muted,fontSize = 12.sp,lineHeight = 18.sp)
            }
            Text(row.text,Modifier.padding(top = 8.dp),color = Ink,fontSize = 16.sp,lineHeight = 25.sp,
                maxLines = if (expanded) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!expanded) truncated = it.hasVisualOverflow })
            if (truncated || expanded) {
                TextButton(onClick = { expanded = !expanded },contentPadding = PaddingValues(0.dp)) {
                    Text(if (expanded) "收起" else "展开全文")
                }
            }
            FlowRow(Modifier.padding(top = if (truncated || expanded) 0.dp else 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (row.likes >= 0) {
                    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Symbol(Glyph.Heart,Muted,15.dp)
                        Text("${row.likes} 赞",fontSize = 13.sp,color = Muted)
                    }
                }
                if (row.replies >= 0) Text("${row.replies} 条回复",fontSize = 13.sp,color = Muted)
            }
        }
    }
    HorizontalDivider(color = Muted.copy(alpha = .14f))
}

@Composable
internal fun CommentCandidate(target: CommentTarget, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button,onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TargetDescription(target)
        Symbol(Glyph.Right,Muted,18.dp)
    }
    HorizontalDivider(color = Muted.copy(alpha = .14f))
}

@Composable
internal fun CommentSource(target: CommentTarget, onChange: () -> Unit, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
        .background(MaterialTheme.colorScheme.secondaryContainer).padding(start = 14.dp,end = 14.dp,top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TargetDescription(target)
        }
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onChange) { Text("更换") }
            TextButton(onClick = onOpen) {
                Text(if (target.site == CommentSite.Bili) "查看原视频" else "去${target.site.label}")
                Symbol(Glyph.Right,Blue,16.dp)
            }
        }
    }
}

@Composable
private fun RowScope.TargetDescription(target: CommentTarget) {
    val size = if (target.site == CommentSite.Bili) Modifier.size(80.dp,48.dp) else Modifier.size(48.dp)
    Box(size.clip(RoundedCornerShape(9.dp))) {
        CommentImage(target.cover) {
            Canvas(Modifier.fillMaxSize()) { drawLandscape(target.id.hashCode()) }
        }
    }
    Column(Modifier.weight(1f)) {
        Text(target.title,fontWeight = FontWeight.SemiBold,color = Ink,fontSize = 15.sp,
            lineHeight = 21.sp,maxLines = 2,overflow = TextOverflow.Ellipsis)
        if (target.subtitle.isNotBlank()) Text(target.subtitle,color = Muted,fontSize = 13.sp,
            lineHeight = 19.sp,maxLines = 2,overflow = TextOverflow.Ellipsis)
    }
}
