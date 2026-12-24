package tn.tunisoum.app.ui.components

import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import tn.tunisoum.app.R
import tn.tunisoum.app.ui.ltr
import tn.tunisoum.domain.MediaItem

/** Zoom calculé hors de l'interface pour pouvoir être testé. */
data class ZoomState(val scale: Float = 1f, val offset: Offset = Offset.Zero) {
    fun transform(centroid: Offset, pan: Offset, zoom: Float, size: IntSize): ZoomState {
        val next = (scale * zoom).coerceIn(1f, MAX)
        val center = Offset(size.width / 2f, size.height / 2f)
        val moved = (offset + center - centroid) * (next / scale) + centroid - center + pan
        val limX = size.width * (next - 1) / 2; val limY = size.height * (next - 1) / 2
        return ZoomState(next, Offset(moved.x.coerceIn(-limX, limX), moved.y.coerceIn(-limY, limY)))
    }
    fun toggle(at: Offset, size: IntSize) = if (scale > 1.05f) ZoomState() else transform(at, Offset.Zero, 2.5f, size)
    companion object { const val MAX = 5f }
}

@Composable
fun ZoomableImage(item: MediaItem, description: String, onZoomed: (Boolean) -> Unit) {
    var z by remember(item.id) { mutableStateOf(ZoomState()) }
    var shown by remember(item.id) { mutableStateOf(ZoomState()) }
    val progress = remember(item.id) { Animatable(1f) }; val scope = rememberCoroutineScope()
    LaunchedEffect(z.scale > 1f) { onZoomed(z.scale > 1f) }
    val view = if (progress.isRunning) ZoomState(shown.scale + (z.scale - shown.scale) * progress.value, shown.offset + (z.offset - shown.offset) * progress.value) else z
    AsyncImage(item.hd, description, Modifier.fillMaxSize()
        .pointerInput(item.id) { detectTapGestures(onDoubleTap = { p -> shown = z; z = z.toggle(p, size); scope.launch { progress.snapTo(0f); progress.animateTo(1f) } }) }
        .pointerInput(item.id) { awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            do {
                val e = awaitPointerEvent()
                // À l'échelle 1, un doigt fait défiler la galerie ; deux doigts, ou une image zoomée, déplacent la photo.
                if (e.changes.count { it.pressed } > 1 || z.scale > 1f) {
                    val c = e.calculateCentroid(useCurrent = false)
                    if (c != Offset.Unspecified) z = z.transform(c, e.calculatePan(), e.calculateZoom(), size)
                    e.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            } while (e.changes.any { it.pressed })
        } }
        .graphicsLayer { scaleX = view.scale; scaleY = view.scale; translationX = view.offset.x; translationY = view.offset.y }, contentScale = ContentScale.Fit)
}

@Composable
fun VideoPlayer(path: String, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.video)
    AndroidView({ c -> VideoView(c).apply { val mc = MediaController(c); mc.setAnchorView(this); setMediaController(mc); setVideoPath(path); setOnPreparedListener { start() } } }, modifier.semantics { contentDescription = label }, onRelease = { it.stopPlayback() })
}

@Composable
fun FullscreenGallery(media: List<MediaItem>, start: Int, title: String, onClose: (Int) -> Unit) {
    val pager = rememberPagerState(start) { media.size }
    var zoomed by remember { mutableStateOf(false) }
    Dialog({ onClose(pager.currentPage) }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed, key = { media[it].id }) { i ->
                val m = media[i]
                if (m.video) Box(Modifier.fillMaxSize(), Alignment.Center) { if (pager.currentPage == i) VideoPlayer(m.hd, Modifier.fillMaxWidth()) }
                else ZoomableImage(m, "$title ${i + 1}") { if (pager.currentPage == i) zoomed = it }
            }
            Row(Modifier.fillMaxWidth().safeDrawingPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ onClose(pager.currentPage) }, colors = IconButtonDefaults.iconButtonColors(Color(0x99000000), Color.White)) { Icon(Icons.Rounded.Close, stringResource(R.string.close)) }
                Spacer(Modifier.weight(1f))
                Surface(color = Color(0x99000000), contentColor = Color.White, shape = MaterialTheme.shapes.small) { Text(ltr("${pager.currentPage + 1} / ${media.size}"), Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge) }
            }
            if (!zoomed && !media[pager.currentPage].video) Text(stringResource(R.string.zoom_hint), Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(20.dp), color = Color(0xFFDDDDDD), style = MaterialTheme.typography.bodySmall)
        }
    }
}
