/*
 * Pairing: the steps, a camera scanner for the desktop's QR code, and "paste a link"
 * as a fallback. The invitation link is used once, in memory, and never kept.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.developerLog

import ai.sovra.remote.data.Phase
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.Outcome
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.Executors
import kotlinx.coroutines.launch

private val STEPS = listOf(
    "Open Sovra on the computer you want to add. In Settings, give it a name like Home or Work and choose “Save name”.",
    "Choose “Use Sovra from your phone”. If you don’t see a code, choose “Start phone control” or “Pair another phone”.",
    "Tap “Scan the code” below and point your camera at it.",
)

class PairingNames(phone: String) {
    var phoneName by mutableStateOf(phone)
}

@Composable
private fun NameField(label: String, value: String, onChange: (String) -> Unit, hint: String? = null) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.control)
    Column(verticalArrangement = Arrangement.spacedBy(Space.snug)) {
        SText(label, style = Type.caption, tone = TextTone.Secondary)
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Layout.control)
                .typingBox(p, shape)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value, { if (it.length <= 80) onChange(it) },
                Modifier.fillMaxWidth().semantics { contentDescription = label },
                singleLine = true, textStyle = Type.body.copy(color = p.text), cursorBrush = SolidColor(p.ring),
            )
        }
        hint?.let { SText(it, style = Type.caption, tone = TextTone.Muted) }
    }
}

@Composable
fun PairScreen(store: RemoteStore, names: PairingNames, onScan: () -> Unit, onPaired: () -> Unit, onTour: () -> Unit) {
    val p = LocalPalette.current
    val state by store.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf(false) }

    val computers = remember(store, state.desktop) { store.computers }
    val savedComputers = computers.filter { state.desktop == null || it.address.device == state.desktop?.address?.device }
    val pasteLink: () -> Unit = {
        error = null
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val link = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        if (!link.startsWith("sovra://remote-control")) {
            error = "Your clipboard does not hold a Sovra pairing link. Copy it on your computer first."
        } else {
            busy = true
            scope.launch {
                // Clear the invitation before pairing so cancellation cannot leave it behind.
                if (Build.VERSION.SDK_INT >= 28) clipboard.clearPrimaryClip() else clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
                val result = store.pair(link, names.phoneName)
                busy = false
                if (result is Outcome.Failed) error = result.message else onPaired()
            }
        }
    }

    val hero: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.medium),
        ) {
            Logo(76.dp)
            SText(
                when {
                    state.desktop != null -> "Add a computer"
                    computers.isNotEmpty() -> "Choose a computer"
                    else -> "Use Sovra from your phone"
                },
                Modifier.semantics { heading() },
                style = Type.pageTitle.copy(textAlign = TextAlign.Center),
            )
            if (computers.isEmpty()) SText(
                "Chat with Sovra and manage the coding sessions on your computer from wherever you are.",
                style = Type.body.copy(textAlign = TextAlign.Center), tone = TextTone.Secondary,
            )
        }
    }

    val body: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(Space.large)) {
            if (savedComputers.isNotEmpty()) {
                GroupedSection(header = "Saved computers") {
                    savedComputers.forEachIndexed { index, saved ->
                        val label = if (saved.address.device == state.desktop?.address?.device) "Back to" else "Open"
                        GroupedRow(
                            title = "$label ${saved.name}",
                            icon = SovraIcons.Computer,
                            chevron = true,
                            enabled = !busy,
                            showDivider = index < savedComputers.lastIndex,
                            onClick = { if (store.selectComputer(saved.address.device)) onPaired() },
                        )
                    }
                }
            }
            if (state.phase == Phase.Revoked) NoticeBanner(ai.sovra.remote.data.Tone.Warning, state.detail ?: "Your computer no longer recognises this phone. Pair again.")
            state.notice?.let { NoticeBanner(it.tone, it.text) { store.setNotice(null) } }
            GroupedSection(header = if (computers.isNotEmpty()) "Connect a new computer" else "How to connect") {
                STEPS.forEachIndexed { index, step ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            Modifier.size(26.dp).clip(CircleShape).background(p.selection),
                            contentAlignment = Alignment.Center,
                        ) {
                            SText("${index + 1}", style = Type.label, tone = TextTone.Link)
                        }
                        SText(step, Modifier.weight(1f), style = Type.body)
                    }
                    if (index < STEPS.lastIndex) {
                        HorizontalDivider(Modifier.padding(start = Space.medium + 38.dp), thickness = 0.5.dp, color = p.hairline)
                    }
                }
            }
            error?.let { NoticeBanner(ai.sovra.remote.data.Tone.Danger, it) }
            pairingStatusText(busy)?.let { NoticeBanner(ai.sovra.remote.data.Tone.Info, it) }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SButton("Scan the code", onScan, Modifier.fillMaxWidth(), variant = ButtonVariant.Primary, enabled = !busy)
                SButton(if (busy) "Pairing…" else "Paste a pairing link instead", pasteLink, Modifier.fillMaxWidth(), variant = ButtonVariant.Secondary, enabled = !busy)
            }
            if (naming) {
                NameField("This phone's name", names.phoneName, { names.phoneName = it }, "Shown on your computer so you can recognise and forget it.")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                    SButton("Change this phone’s name (optional)", { naming = true }, Modifier.fillMaxWidth(), variant = ButtonVariant.Ghost, compact = true)
                    SButton("How does this work?", onTour, Modifier.fillMaxWidth(), variant = ButtonVariant.Ghost, compact = true)
                }
            }
            if (naming) {
                SButton("How does this work?", onTour, Modifier.fillMaxWidth(), variant = ButtonVariant.Ghost, compact = true)
            }
            SText(
                "Private and encrypted from end to end. Works on Wi-Fi or mobile data while your computer is awake and Sovra is running.",
                style = Type.caption.copy(textAlign = TextAlign.Center), tone = TextTone.Muted, modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(p.canvas).safeDrawingPadding()) {
        val landscapeSplit = maxWidth >= 600.dp && maxHeight < 520.dp
        if (landscapeSplit) {
            Readable(Modifier.fillMaxSize(), maxWidth = 960.dp) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = Space.extra, vertical = Space.medium),
                    horizontalArrangement = Arrangement.spacedBy(Space.extra),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(0.42f).verticalScroll(rememberScrollState())) { hero() }
                    Box(Modifier.weight(0.58f).verticalScroll(rememberScrollState())) { body() }
                }
            }
        } else {
            Readable(Modifier.fillMaxSize()) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.large, vertical = Space.extra),
                    verticalArrangement = Arrangement.spacedBy(Space.large),
                ) {
                    hero()
                    body()
                }
            }
        }
    }
}

/** Pairs with a link from the camera or a `sovra://remote-control` deep link, once. */
@Composable
fun PairingLink(store: RemoteStore, names: PairingNames, link: String, replacing: String? = null, onDone: (Boolean) -> Unit) {
    val p = LocalPalette.current
    var failure by remember { mutableStateOf<String?>(null) }
    var agreed by remember(link) { mutableStateOf(replacing == null) }
    if (!agreed) {
        BackHandler { onDone(false) }
        Readable(Modifier.fillMaxSize().background(p.canvas).safeDrawingPadding()) {
            Column(
                // Scrolls: with large text or a small screen the two buttons must stay reachable.
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.large),
                verticalArrangement = Arrangement.spacedBy(Space.medium, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SText("Pair with a different computer?", style = Type.pageTitle.copy(textAlign = TextAlign.Center), modifier = Modifier.semantics { heading() })
                Card(subtle = true) {
                    SText(
                        "This phone is paired with $replacing. The link you opened may be for another computer. " +
                            "You can switch back to $replacing at any time. Only continue if you opened this link yourself.",
                        tone = TextTone.Secondary,
                    )
                }
                SButton("Stay with $replacing", { onDone(false) }, Modifier.fillMaxWidth(), variant = ButtonVariant.Primary)
                SButton("Pair with the other computer", { agreed = true }, Modifier.fillMaxWidth(), variant = ButtonVariant.Secondary)
            }
        }
        return
    }
    BackHandler { onDone(false) }
    LaunchedEffect(link) {
        when (val result = store.pair(link, names.phoneName)) {
            is Outcome.Ok -> onDone(true)
            is Outcome.Failed -> failure = result.message
        }
    }
    Readable(Modifier.fillMaxSize().background(p.canvas).safeDrawingPadding()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.large),
            verticalArrangement = Arrangement.spacedBy(Space.medium, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val message = failure
            if (message != null) {
                NoticeBanner(ai.sovra.remote.data.Tone.Danger, message)
                var details by remember { mutableStateOf(false) }
                SButton(if (details) "Hide technical details" else "Show technical details", { details = !details }, Modifier.fillMaxWidth(), variant = ButtonVariant.Ghost)
                if (details) DeveloperPanel("pairing failed", null, ::developerLog)
                SButton("Back to pairing", { onDone(false) }, Modifier.fillMaxWidth(), variant = ButtonVariant.Primary)
            } else {
                CircularProgressIndicator(color = p.ring)
                SText(pairingStatusText(true).orEmpty(), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, tone = TextTone.Secondary)
                SButton("Cancel", { onDone(false) }, Modifier.fillMaxWidth(), variant = ButtonVariant.Ghost)
            }
        }
    }
}

@Composable
fun ScanScreen(
    onCode: (String) -> Unit,
    onCancel: () -> Unit,
    prompt: String = "Point your camera at the code on your computer.",
    accept: (String) -> Boolean = { it.startsWith("sovra://remote-control") },
) {
    val context = LocalContext.current
    var allowed by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var asked by remember { mutableStateOf(false) }
    val p = LocalPalette.current
    val hasCamera = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        asked = true
    }
    LaunchedEffect(Unit) { if (hasCamera && !allowed) request.launch(Manifest.permission.CAMERA) }
    // Back from Settings with the camera allowed: start scanning without another tap.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }

    Box(Modifier.fillMaxSize().background(p.scannerBackground)) {
        if (hasCamera && allowed) CameraScanner(onCode, accept)
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(Space.large),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Readable {
                SText(
                    when {
                        !hasCamera -> "This device has no camera. Go back and paste the link instead."
                        allowed -> prompt
                        asked -> "Sovra needs the camera to scan the code. Allow it in Settings, or paste the link instead."
                        else -> ""
                    },
                    style = Type.sectionTitle.copy(color = p.scannerText, textAlign = TextAlign.Center),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (hasCamera && allowed) {
                Box(
                    Modifier
                        .size(220.dp)
                        .border(2.dp, p.scannerText.copy(alpha = 0.65f), RoundedCornerShape(Radius.sheet)),
                )
            }
            Readable {
                Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    // One tap to the setting the message asks for.
                    if (hasCamera && asked && !allowed) {
                        SButton("Open Settings", {
                            context.startActivity(
                                android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null)),
                            )
                        }, Modifier.fillMaxWidth(), variant = ButtonVariant.Primary)
                    }
                    // The picture of the camera is behind it, so it gets a ground of its own.
                    SButton("Cancel", onCancel, Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.field)).background(p.canvas))
                }
            }
        }
    }
}

@Composable
private fun CameraScanner(onCode: (String) -> Unit, accept: (String) -> Boolean) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    var found by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { executor.shutdown() } }
    AndroidView(
        factory = { context ->
            val view = PreviewView(context)
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                val provider = future.get()
                val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(executor) { image ->
                    try {
                        val plane = image.planes[0]
                        val bytes = ByteArray(plane.buffer.remaining()).also { plane.buffer.get(it) }
                        val text = readPairingCode(bytes, plane.rowStride, image.width, image.height, accept)
                        if (text != null && !found) {
                            found = true
                            ContextCompat.getMainExecutor(context).execute { onCode(text) }
                        }
                    } finally {
                        image.close()
                    }
                }
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }, ContextCompat.getMainExecutor(context))
            view
        },
        modifier = Modifier.fillMaxSize(),
    )
}

private val QR_HINTS = mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true)

/**
 * A Sovra link matching [accept] from one camera frame's luminance (the Y plane, `rowStride`
 * bytes per row), or null when the frame holds no QR code or a code that does not match.
 */
internal fun readPairingCode(
    luminance: ByteArray,
    rowStride: Int,
    width: Int,
    height: Int,
    accept: (String) -> Boolean = { it.startsWith("sovra://remote-control") },
): String? {
    val source = PlanarYUVLuminanceSource(luminance, rowStride, height, 0, 0, width, height, false)
    val text = runCatching { QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), QR_HINTS).text }.getOrNull()
    return text?.takeIf(accept)
}
