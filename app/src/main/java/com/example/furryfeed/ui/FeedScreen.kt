package com.example.furryfeed.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.furryfeed.FurColors
import com.example.furryfeed.R
import com.example.furryfeed.data.ContentMode
import com.example.furryfeed.data.Downloader
import com.example.furryfeed.data.SourceConfig
import com.example.furryfeed.data.VideoItem

private val Scrim = Color(0xB314101F)

private fun sourceColor(id: String): Color = when (id) {
    "e621" -> Color(0xFF3B7DDD)
    "reddit" -> Color(0xFFFF5700)
    "bluesky" -> Color(0xFF1185FE)
    "mastodon" -> Color(0xFF6364FF)
    "telegram" -> Color(0xFF2AABEE)
    "x" -> Color(0xFF8899A6)
    else -> FurColors.Violet
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class, androidx.media3.common.util.UnstableApi::class)
@Composable
fun FeedScreen(vm: FeedViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showSettings by remember { mutableStateOf(false) }
    var pendingDownload by remember { mutableStateOf<VideoItem?>(null) }

    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = true
        }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }

    // Ставим видео на паузу, когда приложение уходит в фон
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> player.pause()
                Lifecycle.Event.ON_RESUME -> player.play()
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
                "Это видео нельзя скачать напрямую, откройте пост кнопкой рядом",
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

    val pagerState = rememberPagerState(pageCount = { state.items.size })
    val currentItems by rememberUpdatedState(state.items)

    // Ключ по наличию элементов: при подгрузке новых видео эффект не перезапускается,
    // а после обновления ленты запускается заново и включает первое видео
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

    LaunchedEffect(pagerState, state.feedVersion, state.items.isNotEmpty()) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            val list = currentItems
            val item = list.getOrNull(page)
            if (item == null) {
                player.clearMediaItems()
            } else {
                player.setMediaItem(MediaItem.fromUri(item.playUrl))
                player.prepare()
                player.play()
            }
            if (list.isNotEmpty() && page >= list.size - 5) vm.loadMore()
        }
    }

    Box(Modifier.fillMaxSize()) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { player.playWhenReady = !player.playWhenReady })
                },
        ) { page ->
            val item = state.items.getOrNull(page) ?: return@VerticalPager
            Box(Modifier.fillMaxSize()) {
                if (page == pagerState.settledPage) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                this.player = player
                            }
                        },
                    )
                }

                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Scrim)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Column(Modifier.padding(end = 72.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Badge(item.sourceLabel, sourceColor(item.source))
                            if (item.rating == "q" || item.rating == "e") Badge("18+", FurColors.Pink)
                        }
                        Spacer(Modifier.height(8.dp))
                        item.author?.let { name ->
                            val canOpen = item.authorKey != null && state.author == null
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clickable(enabled = canOpen) {
                                        vm.openAuthor(item, pagerState.settledPage)
                                    }
                                    .padding(vertical = 2.dp),
                            ) {
                                if (item.authorKey != null) {
                                    Icon(
                                        Icons.Filled.Person,
                                        contentDescription = null,
                                        tint = FurColors.Orange,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                }
                                Text(name, color = FurColors.Cream, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                if (canOpen) {
                                    Text(
                                        "  все видео ›",
                                        color = FurColors.Orange,
                                        fontSize = 13.sp,
                                    )
                                }
                            }
                        }
                        item.caption?.let {
                            Text(
                                it,
                                color = FurColors.Cream.copy(alpha = 0.85f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (item.tags.isNotEmpty()) {
                            Text(
                                item.tags.joinToString(" ") { "#$it" },
                                color = FurColors.Orange,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Column(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 8.dp, bottom = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val fav = item.id in state.favorites
                    IconButton(onClick = { vm.toggleFavorite(item.id) }) {
                        Icon(
                            painterResource(if (fav) R.drawable.ic_paw_filled else R.drawable.ic_paw),
                            contentDescription = "Лапка",
                            tint = if (fav) FurColors.Pink else FurColors.Cream,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    if (item.score > 0) {
                        Text(item.score.toString(), color = FurColors.Cream, fontSize = 12.sp)
                    }
                    IconButton(onClick = { onDownload(item) }) {
                        Icon(
                            Icons.Filled.Download,
                            contentDescription = "Скачать",
                            tint = if (item.downloadUrl != null) FurColors.Orange else FurColors.Cream.copy(alpha = 0.4f),
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    item.postUrl?.let { link ->
                        IconButton(onClick = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
                        }) {
                            Icon(
                                Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = "Открыть пост",
                                tint = FurColors.Cream,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }
            }
        }

        // Верхняя панель: логотип, настройки и чипы источников
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Color(0x6614101F))
                .statusBarsPadding()
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_paw_filled),
                    contentDescription = null,
                    tint = FurColors.Orange,
                    modifier = Modifier.size(26.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("FurryFeed", color = FurColors.Orange, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { showSettings = true }) {
                    Icon(Icons.Filled.Settings, contentDescription = "Настройки", tint = FurColors.Cream)
                }
            }
            val author = state.author
            if (author != null) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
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
                        Text(author.display, color = FurColors.Cream, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(
                            "Все видео автора · ${author.sourceLabel}",
                            color = FurColors.Orange,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            } else {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(ContentMode.values().toList()) { m ->
                        SourceChip(m.label, state.mode == m) { vm.setMode(m) }
                    }
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        SourceChip("Все сайты", state.activeFilter == null) { vm.setFilter(null) }
                    }
                    items(vm.allSources.filter { it.first in state.enabledSources }) { (id, label) ->
                        SourceChip(label, state.activeFilter == id) { vm.setFilter(id) }
                    }
                }
            }
            if (state.errors.isNotEmpty()) {
                Text(
                    state.errors.joinToString("\n"),
                    color = FurColors.Pink,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 4,
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .background(Scrim, RoundedCornerShape(8.dp))
                        .padding(8.dp),
                )
            }
        }

        if (state.loading && state.items.isEmpty()) {
            CircularProgressIndicator(Modifier.align(Alignment.Center), color = FurColors.Orange)
        }
        if (!state.loading && state.items.isEmpty()) {
            Column(
                Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    painterResource(R.drawable.ic_paw),
                    contentDescription = null,
                    tint = FurColors.Violet,
                    modifier = Modifier.size(56.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "Тут пока пусто. Измени теги, включи другие источники или попробуй ещё раз.",
                    color = FurColors.Cream,
                )
                TextButton(onClick = { vm.refresh() }) { Text("Обновить", color = FurColors.Orange) }
            }
        }
    }

    if (showSettings) {
        SettingsDialog(
            state = state,
            allSources = vm.allSources,
            onApply = vm::applySettings,
            onDismiss = { showSettings = false },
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
            .background(color, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Scrim,
            labelColor = FurColors.Cream,
            selectedContainerColor = FurColors.Orange,
            selectedLabelColor = FurColors.Bg,
        ),
    )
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
private fun SettingsDialog(
    state: FeedState,
    allSources: List<Pair<String, String>>,
    onApply: (String, String, SourceConfig, Set<String>, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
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
    var adult by remember { mutableStateOf(state.adultEnabled) }
    var askAge by remember { mutableStateOf(false) }
    var ageConfirmed by remember { mutableStateOf(false) }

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
                    "Без API и аккаунта. Работает только в режиме 18+, потому что Telegram не помечает откровенный контент.",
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
                Field("Теги для поиска (через пробел)", search, { search = it })
                Field("Чёрный список", blacklist, { blacklist = it })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Режим 18+", Modifier.weight(1f))
                    Switch(
                        checked = adult,
                        onCheckedChange = { if (it) askAge = true else adult = false },
                        colors = SwitchDefaults.colors(checkedTrackColor = FurColors.Pink),
                    )
                }
                Text(
                    "Материалы с несовершеннолетними персонажами блокируются всегда.",
                    style = MaterialTheme.typography.bodySmall,
                )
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
                    adult,
                )
                onDismiss()
            }) { Text("Применить", color = FurColors.Orange) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
    )

    if (askAge) {
        AlertDialog(
            onDismissRequest = { askAge = false },
            containerColor = FurColors.Surface,
            titleContentColor = FurColors.Cream,
            textContentColor = FurColors.Cream,
            title = { Text("Подтверждение возраста") },
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { ageConfirmed = !ageConfirmed },
                ) {
                    Checkbox(
                        checked = ageConfirmed,
                        onCheckedChange = { ageConfirmed = it },
                        colors = CheckboxDefaults.colors(checkedColor = FurColors.Orange),
                    )
                    Text("Мне есть 18 лет, и я хочу видеть контент 18+")
                }
            },
            confirmButton = {
                TextButton(
                    enabled = ageConfirmed,
                    onClick = { adult = true; askAge = false },
                ) { Text("Включить", color = if (ageConfirmed) FurColors.Orange else FurColors.Cream) }
            },
            dismissButton = { TextButton(onClick = { askAge = false }) { Text("Отмена") } },
        )
    }
}
