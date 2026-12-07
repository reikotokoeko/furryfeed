package com.example.furryfeed.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.view.LayoutInflater
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.furryfeed.FurColors
import com.example.furryfeed.R
import com.example.furryfeed.data.ContentMode
import com.example.furryfeed.data.Downloader
import com.example.furryfeed.data.SourceConfig
import com.example.furryfeed.data.VideoItem
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Whatshot
import kotlin.math.abs

private val ScrimDark = Color(0xF2100C1A)
private val Accent = listOf(FurColors.Orange, FurColors.Pink)

private fun sourceColor(id: String): Color = when (id) {
    "e621" -> Color(0xFF3B7DDD)
    "reddit" -> Color(0xFFFF5700)
    "bluesky" -> Color(0xFF1185FE)
    "mastodon" -> Color(0xFF6364FF)
    "telegram" -> Color(0xFF2AABEE)
    "x" -> Color(0xFF8899A6)
    "peertube" -> Color(0xFFF1680D)
    "furbooru" -> Color(0xFF2FB5A5)
    "lemmy" -> Color(0xFF00BC8C)
    else -> FurColors.Violet
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(vm: FeedViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var showSettings by remember { mutableStateOf(false) }
    var showAge by remember { mutableStateOf(false) }
    var pendingFemboy by remember { mutableStateOf(false) }
    var showErrors by remember { mutableStateOf(false) }
    var errorsHidden by remember { mutableStateOf(false) }
    var pendingDownload by remember { mutableStateOf<VideoItem?>(null) }
    var paused by remember { mutableStateOf(false) }
    val pausedNow by rememberUpdatedState(paused)

    val pool = remember { PlayerPool(context) }
    DisposableEffect(Unit) { onDispose { pool.release() } }

    val pagerState = rememberPagerState(pageCount = { state.items.size })
    val currentItems by rememberUpdatedState(state.items)

    // Ставим видео на паузу, когда приложение уходит в фон
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> pool.pauseAll()
                Lifecycle.Event.ON_RESUME ->
                    if (!pausedNow) pool.setPlaying(pagerState.settledPage, true)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun startDownload(item: VideoItem) {
        val ok = Downloader.enqueue(context, item)
        Toast.makeText(
            context,
            if (ok) "Скачивание началось, файл появится в Movies/FurryFeed" else "Не удалось начать скачивание",
            Toast.LENGTH_LONG,
        ).show()
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val item = pendingDownload
        pendingDownload = null
        if (granted && item != null) {
            startDownload(item)
        } else {
            Toast.makeText(context, "Нужно разрешение на сохранение файлов", Toast.LENGTH_LONG).show()
        }
    }

    fun onDownload(item: VideoItem) {
        if (item.downloadUrl == null) {
            Toast.makeText(
                context,
                "Это видео нельзя скачать напрямую, откройте пост кнопкой ниже",
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        val needsPermission = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pendingDownload = item
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            startDownload(item)
        }
    }

    // Кнопка «Назад» закрывает страницу автора и возвращает в общую ленту
    BackHandler(enabled = state.author != null) { vm.closeAuthor() }

    // При открытии страницы автора листаем в начало
    LaunchedEffect(state.author?.key, state.author?.source) {
        if (state.author != null) pagerState.scrollToPage(0)
    }

    // После закрытия страницы автора возвращаемся к видео, на котором были
    LaunchedEffect(state.restorePage, state.items.size) {
        val target = state.restorePage
        if (target != null && state.items.size > target) {
            pagerState.scrollToPage(target)
            vm.clearRestore()
        }
    }

    LaunchedEffect(state.errors) { errorsHidden = false }
    LaunchedEffect(pagerState.settledPage, state.feedVersion) { paused = false }

    // Ключ по версии ленты и наличию элементов: при замене ленты плееры сбрасываются,
    // а при догрузке новых видео эффект не перезапускается
    LaunchedEffect(pagerState, state.feedVersion, state.items.isNotEmpty()) {
        pool.reset()
        snapshotFlow { pagerState.settledPage }.collectLatest { page ->
            val list = currentItems
            vm.onPageSettled(page)
            // Сначала грузится только текущее видео, и лишь когда оно готово, следующее.
            // Так на медленной сети соседи не отбирают скорость у того, что смотрим.
            // Все остальные плееры на паузу, иначе звук предыдущего видео продолжает играть
            pool.pauseAll()
            pool.prepare(page, list.getOrNull(page), true)
            if (list.isNotEmpty() && page >= list.size - 5) vm.loadMore()
            pool.awaitReady(page, 12_000)
            pool.prepare(page + 1, currentItems.getOrNull(page + 1), false)
        }
    }

    // Когда догрузились новые видео, готовим следующее, если его раньше не было
    LaunchedEffect(state.items.size) {
        val page = pagerState.settledPage
        val list = currentItems
        if (list.isNotEmpty() && page >= list.size - 5) vm.loadMore()
    }

    Column(Modifier.fillMaxSize().background(FurColors.Bg)) {
    Box(Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(WindowInsets.navigationBars)) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = {
                        paused = !paused
                        pool.setPlaying(pagerState.settledPage, !paused)
                    })
                },
        ) { page ->
            val item = state.items.getOrNull(page) ?: return@VerticalPager
            Box(Modifier.fillMaxSize()) {
                // Превью видно сразу, пока само видео ещё грузится
                item.thumbUrl?.let { thumb ->
                    AsyncImage(
                        model = thumb,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (abs(page - pagerState.settledPage) <= 1 && pool.isLoaded(page, item.id)) {
                    VideoSurface(pool.forPage(page))
                }

                // Подпись снизу на мягком градиенте
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, ScrimDark)))
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 80.dp, top = 56.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Badge(item.sourceLabel, sourceColor(item.source))
                        if (item.rating == "q" || item.rating == "e") Badge("18+", FurColors.Pink)
                    }

                    item.author?.let { name ->
                        val canOpen = item.authorKey != null && state.author == null
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(enabled = canOpen) {
                                    vm.openAuthor(item, pagerState.settledPage)
                                },
                        ) {
                            Avatar(name, 30.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                name,
                                color = FurColors.Cream,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (canOpen) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "все видео ›",
                                    color = FurColors.Orange,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color(0x33FF8A3D))
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }

                    item.caption?.let {
                        Text(
                            it,
                            color = FurColors.Cream.copy(alpha = 0.9f),
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (item.tags.isNotEmpty()) {
                        Text(
                            item.tags.joinToString(" ") { "#$it" },
                            color = FurColors.Orange,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Кнопки справа в стеклянных кружках
                Column(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 12.dp, bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    val fav = item.id in state.favorites
                    RailButton(
                        onClick = { vm.toggleFavorite(item) },
                        label = if (item.score > 0) item.score.toString() else null,
                    ) {
                        Icon(
                            painterResource(if (fav) R.drawable.ic_paw_filled else R.drawable.ic_paw),
                            contentDescription = "Лапка",
                            tint = if (fav) FurColors.Pink else FurColors.Cream,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    RailButton(onClick = { onDownload(item) }) {
                        Icon(
                            Icons.Filled.Download,
                            contentDescription = "Скачать",
                            tint = if (item.downloadUrl != null) FurColors.Orange else FurColors.Cream.copy(alpha = 0.4f),
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    item.postUrl?.let { link ->
                        RailButton(onClick = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
                        }) {
                            Icon(
                                Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = "Открыть пост",
                                tint = FurColors.Cream,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }
            }
        }

        if (paused && state.items.isNotEmpty()) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(Color(0x66000000)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = "Продолжить",
                    tint = Color.White,
                    modifier = Modifier.size(44.dp),
                )
            }
        }

        // Верхняя панель на градиенте: логотип, вкладка 18+, настройки и фильтры
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(ScrimDark, Color(0x99100C1A), Color.Transparent))
                )
                .statusBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(Accent)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_paw_filled),
                        contentDescription = null,
                        tint = FurColors.Bg,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text("FurryFeed", color = FurColors.Cream, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                Spacer(Modifier.weight(1f))
                Pill("18+", state.adultOnly, listOf(FurColors.Pink, FurColors.Violet)) {
                    if (!state.adultUnlocked) showAge = true else vm.toggleAdultView()
                }
                IconButton(onClick = { showSettings = true }) {
                    Icon(Icons.Filled.Settings, contentDescription = "Настройки", tint = FurColors.Cream)
                }
            }

            val author = state.author
            if (author != null) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { vm.closeAuthor() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Назад",
                            tint = FurColors.Cream,
                        )
                    }
                    Column {
                        Text(
                            author.display,
                            color = FurColors.Cream,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "Все видео автора · ${author.sourceLabel}",
                            color = FurColors.Orange,
                            fontSize = 12.sp,
                        )
                    }
                }
            } else if (state.tab != Tab.LIKED) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(ContentMode.values().toList()) { m ->
                        Pill(m.label, state.mode == m) { vm.setMode(m) }
                    }
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        Pill("Все сайты", state.activeFilter == null) { vm.setFilter(null) }
                    }
                    items(vm.allSources.filter { it.first in state.enabledSources }) { (id, label) ->
                        Pill(label, state.activeFilter == id, dot = sourceColor(id)) { vm.setFilter(id) }
                    }
                }
            }

            if (state.errors.isNotEmpty() && !errorsHidden) {
                Text(
                    "Не ответили: ${state.errors.size} · подробнее",
                    color = FurColors.Pink,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .padding(start = 16.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x33FF5C93))
                        .clickable { showErrors = true }
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }

        if (state.items.isEmpty()) {
            Column(
                Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val transition = rememberInfiniteTransition(label = "paw")
                val pulse by transition.animateFloat(
                    initialValue = 0.85f,
                    targetValue = 1.1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(700, easing = FastOutSlowInEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "pulse",
                )
                val scale = if (state.loading) pulse else 1f
                Icon(
                    painterResource(R.drawable.ic_paw_filled),
                    contentDescription = null,
                    tint = if (state.loading) FurColors.Orange else FurColors.Violet,
                    modifier = Modifier
                        .size(64.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        },
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    if (state.loading) "Ищу видео…" else if (state.tab == Tab.LIKED) "Тут будут видео, которым ты поставил лапку." else "Тут пока пусто. Попробуй другой режим, включи другие сайты или обнови.",
                    color = FurColors.Cream,
                )
                if (!state.loading && state.tab != Tab.LIKED) {
                    TextButton(onClick = { vm.refresh() }) { Text("Обновить", color = FurColors.Orange) }
                }
            }
        }
    }
    BottomBar(
        tab = state.tab,
        onTab = { t ->
            if (t == Tab.FEMBOY && !state.adultUnlocked) { pendingFemboy = true; showAge = true } else vm.setTab(t)
        },
    )
    }

    if (showSettings) {
        SettingsDialog(
            state = state,
            allSources = vm.allSources,
            onApply = vm::applySettings,
            onClearHistory = vm::clearHistory,
            onDismiss = { showSettings = false },
        )
    }

    if (showAge) {
        AgeDialog(
            onConfirm = {
                showAge = false
                vm.unlockAdult()
                if (pendingFemboy) vm.setTab(Tab.FEMBOY)
                pendingFemboy = false
            },
            onDismiss = { showAge = false; pendingFemboy = false },
        )
    }

    if (showErrors) {
        AlertDialog(
            onDismissRequest = { showErrors = false; errorsHidden = true },
            containerColor = FurColors.Surface,
            titleContentColor = FurColors.Cream,
            textContentColor = FurColors.Cream,
            title = { Text("Не ответили") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.errors.forEach { Text(it, fontSize = 14.sp) }
                    Text(
                        "Остальные сайты работают. Эти можно отключить в настройках.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showErrors = false; errorsHidden = true }) {
                    Text("Понятно", color = FurColors.Orange)
                }
            },
        )
    }
}

/** Видео на TextureView: он не мерцает и не отстаёт, когда страницы листаются. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun BottomBar(tab: Tab, onTab: (Tab) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFF100C1A))
            .navigationBarsPadding()
            .padding(vertical = 6.dp),
    ) {
        @Composable
        fun Item(target: Tab, label: String, icon: @Composable (Color) -> Unit) {
            val color = if (tab == target) FurColors.Orange else FurColors.Cream.copy(alpha = 0.6f)
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { onTab(target) }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                icon(color)
                Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Item(Tab.FEED, "Лента") { Icon(Icons.Filled.Home, null, tint = it, modifier = Modifier.size(24.dp)) }
        Item(Tab.LIKED, "Лайкнутые") {
            Icon(painterResource(R.drawable.ic_paw_filled), null, tint = it, modifier = Modifier.size(24.dp))
        }
        Item(Tab.FEMBOY, "Фембой 18+") { Icon(Icons.Filled.Whatshot, null, tint = it, modifier = Modifier.size(24.dp)) }
    }
}

@Composable
private fun VideoSurface(player: ExoPlayer) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            (LayoutInflater.from(ctx).inflate(R.layout.player_view_texture, null, false) as PlayerView)
                .also { it.player = player }
        },
        update = { it.player = player },
        onRelease = { it.player = null },
    )
}

@Composable
private fun Pill(
    text: String,
    selected: Boolean,
    gradient: List<Color> = Accent,
    dot: Color? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (selected) Brush.horizontalGradient(gradient)
                else Brush.horizontalGradient(listOf(Color(0x33FFFFFF), Color(0x33FFFFFF)))
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text,
            color = if (selected) FurColors.Bg else FurColors.Cream,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun Badge(text: String, color: Color) {
    Text(
        text,
        color = Color.White,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun Avatar(name: String, size: Dp) {
    val initial = name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(FurColors.Violet, FurColors.Pink))),
        contentAlignment = Alignment.Center,
    ) {
        Text(initial, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

@Composable
private fun RailButton(onClick: () -> Unit, label: String? = null, content: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Color(0x66000000))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
        if (label != null) {
            Text(label, color = FurColors.Cream, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = FurColors.Orange, fontWeight = FontWeight.Bold, fontSize = 14.sp)
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, password: Boolean = false) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
    )
}

@Composable
private fun AgeDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    var confirmed by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FurColors.Surface,
        titleContentColor = FurColors.Cream,
        textContentColor = FurColors.Cream,
        title = { Text("Вкладка 18+") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Во вкладке 18+ показывается только откровенный контент, обычного там нет. " +
                        "Переключаться можно кнопкой 18+ вверху.",
                    fontSize = 14.sp,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { confirmed = !confirmed },
                ) {
                    Checkbox(
                        checked = confirmed,
                        onCheckedChange = { confirmed = it },
                        colors = CheckboxDefaults.colors(checkedColor = FurColors.Orange),
                    )
                    Text("Мне есть 18 лет")
                }
            }
        },
        confirmButton = {
            TextButton(enabled = confirmed, onClick = onConfirm) {
                Text("Открыть 18+", color = if (confirmed) FurColors.Orange else FurColors.Cream)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
private fun SettingsDialog(
    state: FeedState,
    allSources: List<Pair<String, String>>,
    onApply: (String, String, SourceConfig, Set<String>) -> Unit,
    onClearHistory: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    var search by remember { mutableStateOf(state.search) }
    var blacklist by remember { mutableStateOf(state.blacklist.joinToString(" ")) }
    var redditSubs by remember { mutableStateOf(state.config.redditSubs) }
    var redditSubsLive by remember { mutableStateOf(state.config.redditSubsLive) }
    var mastodon by remember { mutableStateOf(state.config.mastodonInstances) }
    var telegram by remember { mutableStateOf(state.config.telegramChannels) }
    var bskyHandle by remember { mutableStateOf(state.config.bskyHandle) }
    var bskyPass by remember { mutableStateOf(state.config.bskyPassword) }
    var xToken by remember { mutableStateOf(state.config.xToken) }
    var enabled by remember { mutableStateOf(state.enabledSources) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FurColors.Surface,
        titleContentColor = FurColors.Cream,
        textContentColor = FurColors.Cream,
        title = { Text("Настройки") },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SectionTitle("Источники")
                allSources.forEach { (id, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f))
                        Switch(
                            checked = id in enabled,
                            onCheckedChange = { enabled = if (it) enabled + id else enabled - id },
                            colors = SwitchDefaults.colors(checkedTrackColor = FurColors.Orange),
                        )
                    }
                }

                SectionTitle("Reddit")
                Field("Сабреддиты с рисунками (через пробел)", redditSubs, { redditSubs = it })
                Field("Сабреддиты с живыми (через пробел)", redditSubsLive, { redditSubsLive = it })

                SectionTitle("Mastodon")
                Field("Сайты через пробел", mastodon, { mastodon = it })
                Text(
                    "Лента берётся по хэштегу, ключи не нужны. Поиск использует первое слово как хэштег.",
                    style = MaterialTheme.typography.bodySmall,
                )

                SectionTitle("Telegram")
                Field("Публичные каналы через пробел", telegram, { telegram = it })
                Text(
                    "Без API и аккаунта. Работает только на вкладке 18+, потому что Telegram не помечает откровенный контент.",
                    style = MaterialTheme.typography.bodySmall,
                )

                SectionTitle("Bluesky")
                Field("Логин (name.bsky.social)", bskyHandle, { bskyHandle = it })
                Field("Пароль приложения", bskyPass, { bskyPass = it }, password = true)
                Text(
                    "Нужен пароль приложения из настроек Bluesky, а не основной пароль.",
                    style = MaterialTheme.typography.bodySmall,
                )

                SectionTitle("X (Twitter)")
                Field("Bearer-токен X API", xToken, { xToken = it }, password = true)
                Text(
                    "Поиск в X работает только через официальный API, обычно платный.",
                    style = MaterialTheme.typography.bodySmall,
                )

                SectionTitle("Лента")
                TextButton(onClick = { onClearHistory(); onDismiss() }) {
                    Text("Забыть просмотренное", color = FurColors.Orange)
                }
                Field("Теги для поиска (через пробел)", search, { search = it })
                Field("Чёрный список", blacklist, { blacklist = it })
                Text(
                    "Материалы с несовершеннолетними персонажами блокируются всегда.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("Версия: $version", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onApply(
                    search,
                    blacklist,
                    SourceConfig(
                        redditSubs = redditSubs.trim(),
                        redditSubsLive = redditSubsLive.trim(),
                        mastodonInstances = mastodon.trim(),
                        telegramChannels = telegram.trim(),
                        bskyHandle = bskyHandle.trim(),
                        bskyPassword = bskyPass.trim(),
                        xToken = xToken.trim(),
                    ),
                    enabled,
                )
                onDismiss()
            }) { Text("Применить", color = FurColors.Orange) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
    )
}
