package com.delphi.delphitools.shell

import android.os.Build
import android.view.RoundedCorner
import android.view.View
import androidx.activity.BackEventCompat
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delphi.delphitools.R
import com.delphi.delphitools.canon.CanonButton
import com.delphi.delphitools.canon.CanonButtonKind
import com.delphi.delphitools.canon.CanonGrid
import com.delphi.delphitools.canon.CanonHeading
import com.delphi.delphitools.canon.CanonHost
import com.delphi.delphitools.canon.CanonMetrics
import com.delphi.delphitools.canon.LocalCanonEndPiece
import com.delphi.delphitools.canon.LocalCanonPatternSymbol
import com.delphi.delphitools.canon.canonClickable
import com.delphi.delphitools.canon.pencil
import com.delphi.delphitools.gallery.galleryPages
import com.delphi.delphitools.settings.WebNames
import com.delphi.delphitools.tools.FileExport
import com.delphi.delphitools.tools.LocalToolUndo
import com.delphi.delphitools.tools.ToolUndo
import com.delphi.delphitools.ui.theme.CanonText
import com.delphi.delphitools.ui.theme.LocalDelphiColours
import com.delphi.delphitools.ui.theme.isDarkTheme
import com.delphi.delphitools.widgets.Shortcuts
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// dt-ios Shell/FanMenu.swift FanItemView and Shell.swift StripBackdropView metrics
private val tabGap = 18.dp
private val tabOverhang = 8.dp
private val tabFillet = 12.dp
private val tabCorner = 16.dp
private val ruleWidth = 1.5.dp
private val nameLimit = 280.dp
private val pillHeight = 36.dp
private val pillName = CanonText.title2.copy(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
private val italicSlant = 3.dp
private const val SWAP_MS = 250

// toolbar row over the navigation bar; iOS is 49 pt over a 34 pt home indicator
private val bandRow = 60.dp
private val fadeHeight = 15.dp
private val swapTravel = 14.dp
private val previewCorner = 28.dp
private const val MORPH_OPEN_MS = 380
private const val MORPH_CLOSE_MS = 320
private val morphEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

// fade onto the tile
private const val MORPH_FADE_FROM = 0.55f

// fits the 72 pt vertical item and the tab gap
private val sideBar = 96.dp
private val verticalPillWidth = 72.dp

private val barButton = 44.dp
private val barButtonGap = 8.dp
private val barMargin = 16.dp
private val barBlur = 14.dp
private const val BAR_GLASS = 0.55f

/** dt-ios SceneDelegate.startPage: the tool Settings opens at launch, or null for the home. */
internal fun startToolId(setting: String, recents: List<String>): String? = when (setting) {
    "home" -> null
    "last" -> recents.firstOrNull()
    else -> WebNames.localTool(setting)
}?.let(::toolWithId)?.id

/** The app frame: the page inset in the strip, the tab naming it, and the fan behind the tab. [startSettings]: a settings tab to open. */
@Composable
fun Shell(startTool: String? = null, startSettings: String? = null, splash: Boolean = true) {
    CompositionLocalProvider(LocalShellStores provides rememberShellStores()) { ShellFrame(startTool, startSettings, splash) }
}

@Composable
private fun ShellFrame(startTool: String?, startSettings: String?, splash: Boolean) {
    val c = LocalDelphiColours.current
    val stores = LocalShellStores.current
    var settingsOpen by rememberSaveable { mutableStateOf(startSettings != null) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var favourOpen by remember { mutableStateOf(false) }
    var changelogOpen by rememberSaveable { mutableStateOf(false) }
    var pinning by remember { mutableStateOf(false) }
    var splashing by rememberSaveable { mutableStateOf(splash) }
    val context = LocalContext.current
    var whatsNewDue by remember { mutableStateOf(false) }
    LaunchedEffect(splashing) { if (!splashing && WhatsNew.shouldShow(context)) whatsNewDue = true }
    var toolId by rememberSaveable { mutableStateOf(startTool) }
    val tool = toolId?.let(::toolWithId)
    // rebuilds an open page
    var generation by rememberSaveable { mutableIntStateOf(0) }
    val undo = remember { ToolUndo() }
    val run = WorkflowRun
    val haptics = LocalHapticFeedback.current
    var fanOpen by remember { mutableStateOf(false) }
    val lattice = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val back = remember { Animatable(0f) }
    var backEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    val origins = remember { TileOrigins() }
    // 1: page on tile
    var morph by remember { mutableFloatStateOf(0f) }
    // one morph in flight
    val morphing = remember { arrayOfNulls<Job>(1) }
    var closing by remember { mutableStateOf(false) }
    var tile by remember { mutableStateOf<Rect?>(null) }
    var pageOrigin by remember { mutableStateOf(Offset.Zero) }
    val previewing by remember { derivedStateOf { back.value > 0f || morph > 0f || closing } }
    PredictiveBackHandler(enabled = tool != null) { events ->
        try {
            events.collect {
                backEdge = it.swipeEdge
                back.snapTo(it.progress)
            }
            morphing[0]?.cancel()
            val leaving = toolId
            // home places its tiles
            closing = true
            withFrameNanos {}
            withFrameNanos {}
            tile = origins.current()
            if (tile != null) animate(morph, 1f, animationSpec = tween(MORPH_CLOSE_MS, easing = morphEasing)) { value, _ -> if (toolId == leaving) morph = value }
            // another page opened meanwhile
            if (toolId != leaving || !closing) return@PredictiveBackHandler
            toolId = null
            run.visit(null)
            morphing[0] = scope.launch {
                delay(SWAP_MS.toLong())
                back.snapTo(0f)
                morph = 0f
                closing = false
            }
        } catch (cancelled: CancellationException) {
            closing = false
            morphing[0] = scope.launch {
                launch { animate(morph, 0f, animationSpec = spring()) { value, _ -> morph = value } }
                back.animateTo(0f, spring())
            }
            throw cancelled
        }
    }
    val openFrom: (Tool, String?) -> Unit = open@{ opened, key ->
        // closing home ignores taps
        if (closing && key != null) return@open
        ShareInbox.drop()
        stores.recordUsage(opened.id)
        val from = origins.open(key)
        tile = from
        closing = false
        morph = if (from != null) 1f else 0f
        morphing[0]?.cancel()
        morphing[0] = scope.launch {
            back.snapTo(0f)
            if (from == null) return@launch
            // page composes unseen
            withFrameNanos {}
            withFrameNanos {}
            animate(1f, 0f, animationSpec = tween(MORPH_OPEN_MS, easing = morphEasing)) { value, _ -> morph = value }
        }
        toolId = opened.id
        // before the page composes
        run.visit(opened)
    }
    val open: (Tool) -> Unit = { openFrom(it, null) }
    val openShared: (Tool) -> Unit = {
        generation++
        open(it)
        ShareInbox.opened(it)
    }
    LaunchedEffect(ShareInbox.launch) {
        val launched = ShareInbox.launch ?: return@LaunchedEffect
        settingsOpen = false
        searchOpen = false
        changelogOpen = false
        fanOpen = false
        openShared(launched)
    }
    val covered = settingsOpen || searchOpen || favourOpen || changelogOpen || pinning || whatsNewDue || splashing || ShareInbox.offer != null || run.pendingDiscard != null
    val hidden by rememberUpdatedState(covered || fanOpen)
    val press by rememberUpdatedState { command: ShellCommand ->
        val favourite = (command as? ShellCommand.Favourite)?.let { stores.favouriteTools.getOrNull(it.index) }
        when {
            covered || command is ShellCommand.Favourite && favourite == null -> return@rememberUpdatedState false
            command == ShellCommand.Settings -> settingsOpen = true
            command == ShellCommand.Search -> searchOpen = true
            favourite != null && favourite.id != toolId -> open(favourite)
        }
        fanOpen = false
        true
    }
    DisposableEffect(Unit) {
        val run = { command: ShellCommand -> press(command) }
        ShellKeyboard.run = run
        onDispose { if (ShellKeyboard.run === run) ShellKeyboard.run = null }
    }
    DisposableEffect(context) {
        val app = context.applicationContext
        run.attach(
            File(app.cacheDir, "workflow"),
            open = {
                generation++
                open(it)
            },
            share = { files -> FileExport.open(context, files.map { it.file }, files.first().mimeType) },
        )
        CanonHost.capturesFiles = { run.capturesFiles }
        CanonHost.pendingFiles = { types, multiple ->
            ShareInbox.takeFiles(types, multiple).ifEmpty {
                run.pending(types, multiple).map { FileProvider.getUriForFile(app, "${app.packageName}.files", it) }
            }
        }
        CanonHost.pendingText = ShareInbox::takeText
        onDispose { run.detach() }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(c.accentBg)) {
        // iOS moves the toolbar to a side edge by the verticalBarEdge trait; here every landscape window does
        val vertical = maxWidth > maxHeight
        // ponytail: iOS takes the side from the system's verticalBarEdge, Android has none; the trailing edge
        val barOnLeft = vertical && LocalLayoutDirection.current == LayoutDirection.Rtl
        val edge = when {
            !vertical -> TabEdge.Bottom
            barOnLeft -> TabEdge.Left
            else -> TabEdge.Right
        }
        val safe = WindowInsets.safeDrawing.asPaddingValues()
        val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val left = safe.calculateLeftPadding(LayoutDirection.Ltr) + if (edge == TabEdge.Left) sideBar else 0.dp
        val right = safe.calculateRightPadding(LayoutDirection.Ltr) + if (edge == TabEdge.Right) sideBar else 0.dp
        val band = if (vertical) 0.dp else navigation + bandRow
        val travel = with(LocalDensity.current) { swapTravel.roundToPx() }

        val tape = stores.backdrop.tape?.let { ImageBitmap.imageResource(it) }
        val darkTheme = isDarkTheme()
        val ticket = rememberWorkflowTicket()
        // ponytail: the status bar glyphs ignore the backdrop (iOS: wantsLightGlyphs)
        val drawStrip: DrawScope.() -> Unit = {
            val strip = when (edge) {
                TabEdge.Bottom -> Rect(0f, size.height - band.toPx(), size.width, size.height)
                TabEdge.Left -> Rect(0f, 0f, left.toPx(), size.height)
                TabEdge.Right -> Rect(size.width - right.toPx(), 0f, size.width, size.height)
            }
            val shown = if (edge == TabEdge.Bottom && left + right == 0.dp) strip else size.toRect()
            clipRect(shown.left, shown.top, shown.right, shown.bottom) {
                drawBackdrop(stores.backdrop.base(c, darkTheme), tape, stores.grain, backdropWash(stores.tint), strip, turned = edge == TabEdge.Bottom)
            }
            drawTicket(ticket, edge, strip, if (vertical) 0f else navigation.toPx(), c)
        }
        Canvas(Modifier.fillMaxSize(), drawStrip)
        Box(
            Modifier
                .absolutePadding(left = left, right = right, bottom = band)
                .consumeWindowInsets(PaddingValues.Absolute(left = left, right = right, bottom = if (vertical) navigation else band))
                .fillMaxSize()
                .onGloballyPositioned { pageOrigin = it.positionInWindow() }
                .background(if (previewing) Color.Transparent else c.background)
        ) {
            val pageFrame = Modifier.fillMaxSize().background(c.background).statusBarsPadding().padding(bottom = if (vertical) navigation else 0.dp)
            val home: @Composable () -> Unit = {
                CompositionLocalProvider(LocalHomeCovered provides { hidden }) {
                    ToolLattice(lattice, openFrom, origins, onFavour = { favourOpen = true }, onChangelog = { changelogOpen = true })
                }
            }
            if (previewing && tool != null) Box(pageFrame) { home() }
            AnimatedContent(
                tool to generation,
                transitionSpec = {
                    // home is drawn behind
                    if (morph > 0f) (EnterTransition.None togetherWith ExitTransition.None).apply { if (targetState.first == null) targetContentZIndex = -1f }
                    // the home is already drawn behind the preview
                    else if (back.value > 0f) (EnterTransition.None togetherWith fadeOut(tween(SWAP_MS, easing = EaseOut))).apply { targetContentZIndex = -1f }
                    else (fadeIn(tween(SWAP_MS, easing = EaseOut)) + slideInVertically(tween(SWAP_MS, easing = EaseOut)) { travel })
                        .togetherWith(fadeOut(tween(SWAP_MS, easing = EaseOut)) + slideOutVertically(tween(SWAP_MS, easing = EaseOut)) { travel })
                },
                contentKey = { (shown, fresh) -> shown?.id to fresh },
                label = "page",
            ) { (page, fresh) ->
                Box(
                    Modifier
                        .graphicsLayer {
                            if (page == null) return@graphicsLayer
                            // system back preview pose,
                            // then cropped onto tile
                            val progress = back.value
                            val target = tile
                            val toTile = if (target != null) morph else 0f
                            if (progress == 0f && toTile == 0f) return@graphicsLayer
                            val away = if (backEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                            val preview = 1f - 0.1f * progress
                            val x = when (edge) {
                                TabEdge.Bottom -> size.width * (1 - preview) / 2
                                TabEdge.Left -> 0f
                                TabEdge.Right -> size.width * (1 - preview)
                            } + away * (size.width / 20f - 8.dp.toPx()) * progress
                            val y = if (edge == TabEdge.Bottom) size.height * (1 - preview) else size.height * (1 - preview) / 2
                            val scale = lerp(size.width * preview, target?.width ?: 0f, toTile) / size.width
                            val tall = lerp(size.height * preview, target?.height ?: 0f, toTile)
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = TransformOrigin(0f, 0f)
                            translationX = lerp(x, (target?.left ?: 0f) - pageOrigin.x, toTile)
                            translationY = lerp(y, (target?.top ?: 0f) - pageOrigin.y, toTile)
                            shape = PageCrop(tall / scale, previewCorner.toPx() * progress * (1 - toTile) / scale)
                            clip = true
                            alpha = 1f - ((toTile - MORPH_FADE_FROM) / (1 - MORPH_FADE_FROM)).coerceIn(0f, 1f)
                        }
                        .then(pageFrame)
                ) {
                    if (page == null) home()
                    else ToolPage(page, fresh, undo, open, isOpen = { toolId == page.id && generation == fresh })
                }
            }
            if (!vertical && !previewing) Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(fadeHeight)
                    .background(Brush.verticalGradient(listOf(c.background.copy(alpha = 0f), c.background)))
            )
        }

        key(edge) {
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            val name = tool?.name ?: stores.mascot.toolsName
            val measured = with(density) { measurer.measure(name, pillName, maxLines = 1).size.width.toDp() } + italicSlant
            val items = buildList {
                if (tool == null) {
                    add(BarItem(pencil(R.drawable.pencil_search), "Search") { searchOpen = true })
                    add(BarItem(pencil(R.drawable.pencil_settings), "Settings") { settingsOpen = true })
                    return@buildList
                }
                if (!run.isOnStep && tool.id in toolPages) {
                    val starred = tool.id in stores.favourites
                    add(
                        BarItem(
                            pencil(R.drawable.pencil_star),
                            if (starred) "Remove from favourites" else "Add to favourites",
                            tint = if (starred) starYellow else null,
                        ) { stores.toggleFavourite(tool.id) }
                    )
                    add(BarItem(pencil(R.drawable.pencil_pin), "Pin to home") { if (CanonHost.pinnable == null) Shortcuts.pin(context, tool) else pinning = true })
                }
                undo.undo?.let { add(BarItem(pencil(R.drawable.pencil_undo_2), "Undo", enabled = undo.canUndo, onClick = it)) }
                if (undo.canRedo) undo.redo?.let { add(BarItem(pencil(R.drawable.pencil_redo_2), "Redo", onClick = it)) }
                if (run.isOnStep) {
                    add(
                        BarItem(
                            pencil(if (run.isLast) R.drawable.pencil_download else R.drawable.pencil_arrow_right),
                            if (run.isLast) "Save" else "Next",
                            enabled = !run.isLanding && (run.capturesFiles || run.canAdvance),
                            prominent = true,
                        ) { if (!run.next()) haptics.performHapticFeedback(HapticFeedbackType.Reject) }
                    )
                }
            }
            val barStart = (if (vertical) safe.calculateTopPadding() else safe.calculateLeftPadding(LayoutDirection.Ltr)) + barMargin
            // iOS FanItemView.nameRoom: the bar's margins, 53 pt per sibling button, the item's own padding
            val nameRoom = minOf(nameLimit, maxOf(60.dp, (if (vertical) maxHeight - barStart - 110.dp else maxWidth - 146.dp) - 53.dp * items.size))
            val nameLength = measured.coerceAtMost(nameRoom)
            // tab runs along the page edge, `depth` out of it towards the screen edge
            val tabEnd = (if (vertical) maxHeight else maxWidth) - tabGap
            val content = if (vertical) 10.dp + 28.dp + 8.dp + nameLength + 10.dp else 20.dp + 28.dp + 6.dp + nameLength + 20.dp
            val tabRest = tabEnd - content - tabOverhang * 2
            // layout and draw only
            val tabStart = animateDpAsState(tabRest, tween(SWAP_MS, easing = EaseOut), label = "tab")
            val depth = when (edge) {
                TabEdge.Bottom -> band
                TabEdge.Left -> left
                TabEdge.Right -> right
            } - tabGap
            val pageEdge = when (edge) {
                TabEdge.Bottom -> maxHeight - band
                TabEdge.Left -> left
                TabEdge.Right -> maxWidth - right
            }
            val view = LocalView.current
            // ponytail: iOS flies file chips to the pill and bursts symbols out of it at the end; here the pill only stamps
            val stamp = remember { Animatable(1f) }
            var stamped by remember { mutableIntStateOf(run.captureCount) }
            LaunchedEffect(run.captureCount) {
                if (run.captureCount == stamped) return@LaunchedEffect
                stamped = run.captureCount
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                stamp.snapTo(1.14f)
                stamp.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessMediumLow))
            }
            var homeName by remember { mutableStateOf(stores.mascot) }
            var displayCorner by remember { mutableFloatStateOf(0f) }
            val cornerPosition = if (edge == TabEdge.Left) RoundedCorner.POSITION_BOTTOM_LEFT else RoundedCorner.POSITION_BOTTOM_RIGHT

            // insets reach the view after the first layout and change with rotation and window size
            Canvas(Modifier.fillMaxSize().onGloballyPositioned { displayCorner = view.cornerRadius(cornerPosition) }) {
                val rule = c.foreground.copy(alpha = 0.22f)
                val stroke = ruleWidth.toPx()
                val sideEnd = if (vertical) size.height else pageEdge.toPx()
                if (!vertical) drawLine(rule, Offset(0f, pageEdge.toPx()), Offset(size.width, pageEdge.toPx()), stroke)
                if (left > 0.dp) drawLine(rule, Offset(left.toPx(), 0f), Offset(left.toPx(), sideEnd), stroke)
                if (right > 0.dp) drawLine(rule, Offset(size.width - right.toPx(), 0f), Offset(size.width - right.toPx(), sideEnd), stroke)

                val start = tabStart.value.toPx()
                val end = tabEnd.toPx()
                val d = depth.toPx()
                val corner = maxOf(tabCorner.toPx(), displayCorner - tabGap.toPx()).coerceAtMost(minOf(d, (end - start) / 2))
                val (outline, fill) = tabPaths(edge, start, end, pageEdge.toPx(), d, tabFillet.toPx(), corner)
                drawPath(fill, c.background)
                drawPath(outline, rule, style = Stroke(stroke))
            }

            Box(
                Modifier
                    .layout { measurable, _ ->
                        val start = tabStart.value.roundToPx()
                        val length = tabEnd.roundToPx() - start
                        val across = depth.roundToPx()
                        val placeable = measurable.measure(if (vertical) Constraints.fixed(across, length) else Constraints.fixed(length, across))
                        val out = pageEdge.roundToPx() - if (edge == TabEdge.Left) across else 0
                        layout(placeable.width, placeable.height) { if (vertical) placeable.place(out, start) else placeable.place(start, out) }
                    }
                    .clickable(interactionSource = null, indication = null, role = Role.Button) { fanOpen = true }
                    .clipToBounds()
                    .graphicsLayer {
                        scaleX = stamp.value
                        scaleY = stamp.value
                    }
                    .semantics(mergeDescendants = true) { contentDescription = name }
                    .padding(start = if (vertical) 0.dp else tabOverhang, top = if (vertical) tabOverhang else 0.dp),
            ) {
                PillIcon(tool, if (vertical) Modifier.align(Alignment.TopCenter).padding(top = 10.dp) else Modifier.align(Alignment.CenterStart).padding(start = 20.dp))
                // baseline faces the screen edge
                val place = when (edge) {
                    TabEdge.Bottom -> Modifier.align(Alignment.CenterStart).padding(start = 20.dp + 28.dp + 6.dp)
                    TabEdge.Left -> Modifier.align(Alignment.TopCenter).padding(top = 10.dp + 28.dp + 8.dp).turned(90f)
                    TabEdge.Right -> Modifier.align(Alignment.BottomCenter).padding(bottom = tabOverhang + 10.dp).turned(-90f)
                }
                RollingText(name, pillName, c.foreground, nameRoom, rises = tool != null || homeName != stores.mascot, modifier = place)
                SideEffect { if (tool == null) homeName = stores.mascot }
            }

            val window = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
            items.forEachIndexed { index, item ->
                val along = barStart + (barButton + barButtonGap) * index
                val across = when (edge) {
                    TabEdge.Bottom -> pageEdge + (bandRow - barButton) / 2
                    TabEdge.Left -> pageEdge - depth / 2 - barButton / 2
                    TabEdge.Right -> pageEdge + depth / 2 - barButton / 2
                }
                val x = if (vertical) across else along
                val y = if (vertical) along else across
                BarButton(item, Modifier.offset(x, y)) {
                    // strip in window coordinates
                    inset(-x.toPx(), -y.toPx(), x.toPx() + size.width - window.width, y.toPx() + size.height - window.height, drawStrip)
                }
            }

            if (fanOpen) {
                val item = remember(edge, maxWidth, maxHeight) {
                    val middle = when (edge) {
                        TabEdge.Bottom, TabEdge.Right -> pageEdge + depth / 2
                        TabEdge.Left -> pageEdge - depth / 2
                    }
                    val across = if (vertical) verticalPillWidth / 2 else pillHeight / 2
                    val from = tabRest + tabOverhang
                    val to = tabEnd - tabOverhang
                    with(density) {
                        if (vertical) Rect((middle - across).toPx(), from.toPx(), (middle + across).toPx(), to.toPx())
                        else Rect(from.toPx(), (middle - across).toPx(), to.toPx(), (middle + across).toPx())
                    }
                }
                FanMenu(item, vertical, tool, open) { fanOpen = false }
            }
        }

        SheetVisibility(settingsOpen) { SettingsPane(SettingsTab.of(startSettings)) { settingsOpen = false } }
        SheetVisibility(searchOpen) { SearchOverlay(open) { searchOpen = false } }
        // list outlives the sheet
        val offered = remember { arrayOf(emptyList<Tool>()) }
        ShareInbox.offer?.let { offered[0] = it }
        SheetVisibility(ShareInbox.offer != null) { ShareOverlay(offered[0], onOpen = openShared, onDismiss = ShareInbox::dismiss) }
        SheetVisibility(favourOpen) { stores.favourDialogue?.let { FavourSheet(it) { favourOpen = false } } }
        if (run.pendingDiscard != null) DiscardDialog(run::answerDiscard)
        val pinnable = CanonHost.pinnable
        if (pinning && tool != null && pinnable != null) {
            PinDialog(pinnable.first, onTool = { Shortcuts.pin(context, tool) }, onOther = pinnable.second) { pinning = false }
        }
        if (changelogOpen) ChangelogSheet { changelogOpen = false }
        if (whatsNewDue) WhatsNewSheet { whatsNewDue = false }
        if (splashing) LaunchSplash { splashing = false }
    }
}

internal enum class TabEdge { Left, Right, Bottom }

/** The tab's outline and fill: concave fillets where it leaves the page edge, convex corners at its far end. */
private fun tabPaths(edge: TabEdge, start: Float, end: Float, pageEdge: Float, depth: Float, fillet: Float, corner: Float): Pair<Path, Path> {
    val length = end - start
    // built with x running out of the page and y along it, then placed on `edge`
    val outline = Path().apply {
        moveTo(0f, -fillet)
        arcTo(Rect(Offset(fillet, -fillet), fillet), 180f, -90f, false)
        arcTo(Rect(Offset(depth - corner, corner), corner), -90f, 90f, false)
        arcTo(Rect(Offset(depth - corner, length - corner), corner), 0f, 90f, false)
        arcTo(Rect(Offset(fillet, length + fillet), fillet), -90f, -90f, false)
    }
    val fill = Path().apply {
        addPath(outline)
        // one pixel past the page edge hides the seam
        lineTo(-1f, length + fillet)
        lineTo(-1f, -fillet)
        close()
    }
    val place = Matrix().apply {
        val across = edge == TabEdge.Bottom
        values[Matrix.ScaleX] = if (across) 0f else if (edge == TabEdge.Left) -1f else 1f
        values[Matrix.SkewY] = if (across) 1f else 0f
        values[Matrix.SkewX] = if (across) 1f else 0f
        values[Matrix.ScaleY] = if (across) 0f else 1f
        values[Matrix.TranslateX] = if (across) start else pageEdge
        values[Matrix.TranslateY] = if (across) pageEdge else start
    }
    outline.transform(place)
    fill.transform(place)
    return outline to fill
}

/** The window's corner radius at `position` in px, so the tab corner runs concentric to it; 0 away from a display corner. */
private fun View.cornerRadius(position: Int): Float {
    // ponytail: API 30 has no RoundedCorner, the tab keeps tabCorner there
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 0f
    return rootWindowInsets?.getRoundedCorner(position)?.radius?.toFloat() ?: 0f
}

/** The tab's symbol: the open tool's, its number on a workflow leg, or the home's mascot. */
@Composable
private fun PillIcon(tool: Tool?, modifier: Modifier) {
    val c = LocalDelphiColours.current
    val mascot = LocalShellStores.current.mascot
    val dark = isDarkTheme()
    Crossfade(tool to mascot, modifier, animationSpec = tween(SWAP_MS, easing = EaseOut), label = "pill") { (shown, home) ->
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            if (shown == null) {
                Icon(painterResource(home.drawable), contentDescription = null, tint = home.drawnColour(dark) ?: c.foreground, modifier = Modifier.size(28.dp))
            } else {
                val leg = WorkflowRun.tools.indexOfFirst { it.id == shown.id }.takeIf { it >= 0 }
                Icon(leg?.let { legIcon(it, it) } ?: pencil(shown.icon), contentDescription = null, tint = c.primary, modifier = Modifier.size(22.dp))
            }
        }
    }
}

/** Lays the content out on its side, turned by [degrees]. */
private fun Modifier.turned(degrees: Float) = layout { measurable, _ ->
    val content = measurable.measure(Constraints())
    layout(content.height, content.width) {
        content.placeWithLayer((content.height - content.width) / 2, (content.width - content.height) / 2) { rotationZ = degrees }
    }
}

/** One ViewModelStore per open tool, kept across a configuration change and cleared when the tool closes. */
internal class ToolStores : ViewModel() {
    private val stores = HashMap<String, ViewModelStore>()

    fun of(id: String) = stores.getOrPut(id) { ViewModelStore() }

    fun clear(id: String) {
        stores.remove(id)?.clear()
    }

    override fun onCleared() {
        stores.values.forEach { it.clear() }
        stores.clear()
    }
}

@Composable
private fun ToolPage(tool: Tool, generation: Int, undo: ToolUndo, onOpen: (Tool) -> Unit, isOpen: () -> Boolean) {
    val activity = checkNotNull(LocalViewModelStoreOwner.current)
    val stores: ToolStores = viewModel()
    val key = "${tool.id}#$generation"
    val owner = remember(key, activity) {
        object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory by (activity as HasDefaultViewModelProviderFactory) {
            override val viewModelStore get() = stores.of(key)
        }
    }
    val changingConfigurations = LocalActivity.current
    DisposableEffect(key) {
        onDispose {
            // reopened tool shares store
            if (!isOpen() && changingConfigurations?.isChangingConfigurations != true) stores.clear(key)
        }
    }
    val context = LocalContext.current
    val sticker: (@Composable () -> Unit)? = remember(tool) { if (hasSticker(context, tool)) ({ ToolSticker(tool) }) else null }
    CompositionLocalProvider(
        LocalCanonPatternSymbol provides pencil(tool.icon),
        LocalCanonEndPiece provides sticker,
        LocalViewModelStoreOwner provides owner,
        LocalToolUndo provides undo,
    ) {
        when {
            tool.id == workflowsTool.id -> WorkflowsPage()
            tool.id == experimentsTool.id -> ExperimentsPage(onOpen)
            tool.id == canonGallery.id && galleryPages.isNotEmpty() -> GalleryPages()
            else -> toolPages[tool.id]?.invoke() ?: EmptyPage(tool)
        }
    }
}

@Composable
private fun EmptyPage(tool: Tool) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(pencil(tool.icon), contentDescription = null, tint = LocalDelphiColours.current.border, modifier = Modifier.padding(top = 96.dp).size(96.dp))
        ToolSticker(tool, Modifier.fillMaxWidth())
    }
}

private class BarItem(
    val icon: ImageVector,
    val label: String,
    val enabled: Boolean = true,
    val tint: Color? = null,
    val prominent: Boolean = false,
    val onClick: () -> Unit,
)

/** A circle on the strip: the strip behind it blurred under a wash of the card colour, a rule, the symbol. */
@Composable
private fun BarButton(item: BarItem, modifier: Modifier, strip: DrawScope.() -> Unit) {
    val c = LocalDelphiColours.current
    val ink = if (item.prominent) c.primary else item.tint ?: c.foreground
    Box(
        modifier
            .size(barButton)
            .canonClickable(enabled = item.enabled, onClick = item.onClick)
            .clip(CircleShape)
            .border(ruleWidth, c.foreground.copy(alpha = if (item.prominent) 1f else 0.22f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        // ponytail: Modifier.blur draws nothing extra before API 31; the wash alone backs the button there
        Canvas(Modifier.matchParentSize().blur(barBlur), strip)
        Box(Modifier.matchParentSize().background(if (item.prominent) c.background else c.card.copy(alpha = BAR_GLASS)))
        Icon(item.icon, contentDescription = item.label, tint = ink.copy(alpha = if (item.enabled) 1f else 0.3f), modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun DiscardDialog(answer: (Boolean) -> Unit) {
    val c = LocalDelphiColours.current
    Dialog(onDismissRequest = { answer(false) }) {
        Column(Modifier.width(320.dp).background(c.border).padding(CanonMetrics.frame), verticalArrangement = Arrangement.spacedBy(CanonMetrics.hairline)) {
            CanonHeading("Discard captures?")
            CanonGrid {
                CanonButton("Cancel", Modifier.weight(1f).fillMaxHeight()) { answer(false) }
                CanonButton("Discard", Modifier.weight(1f).fillMaxHeight(), kind = CanonButtonKind.Primary) { answer(true) }
            }
        }
    }
}

@Composable
private fun PinDialog(other: String, onTool: () -> Unit, onOther: () -> Unit, close: () -> Unit) {
    val c = LocalDelphiColours.current
    Dialog(onDismissRequest = close) {
        Column(Modifier.width(320.dp).background(c.border).padding(CanonMetrics.frame), verticalArrangement = Arrangement.spacedBy(CanonMetrics.hairline)) {
            CanonHeading("Pin to home")
            CanonGrid {
                CanonButton("Tool", Modifier.weight(1f).fillMaxHeight()) {
                    close()
                    onTool()
                }
                CanonButton(other, Modifier.weight(1f).fillMaxHeight()) {
                    close()
                    onOther()
                }
            }
        }
    }
}

/** The page's top [tall] px with rounded corners; a rounded outline clips on the render thread on every API level. */
private class PageCrop(val tall: Float, val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Rounded(RoundRect(0f, 0f, size.width, tall, CornerRadius(corner)))
}

/** A page over the shell that rises in and falls away. */
@Composable
private fun SheetVisibility(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible,
        enter = fadeIn(tween(200)) + slideInVertically(tween(250, easing = EaseOut)) { it / 10 },
        exit = fadeOut(tween(150)) + slideOutVertically(tween(200)) { it / 10 },
    ) { content() }
}

@Composable
private fun GalleryPages() {
    val pager = rememberPagerState { galleryPages.size }
    HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
        val (title, content) = galleryPages[page]
        Column(Modifier.fillMaxSize()) {
            CanonHeading("${page + 1}/${galleryPages.size}  $title")
            Box(Modifier.weight(1f)) { content() }
        }
    }
}
