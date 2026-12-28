package net.alummahnow.feature.viewer.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryCategory
import net.alummahnow.core.bridge.catalog.DiscoveryHit
import net.alummahnow.core.bridge.catalog.DiscoveryQuery
import net.alummahnow.core.bridge.catalog.DiscoverySuggestion
import net.alummahnow.core.bridge.model.anyBlocked
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.joinMeta
import net.alummahnow.feature.viewer.R
import net.alummahnow.feature.viewer.discovery.ChannelSubscribeButton
import net.alummahnow.feature.viewer.discovery.DiscoveryCard
import org.json.JSONArray

@Composable
fun ViewerSearchScreen(
    repository: CatalogRepository,
    onBack: (() -> Unit)?,
    onOpen: (type: String, id: String) -> Unit,
    modifier: Modifier = Modifier,
    initialCategory: String? = null,
    voiceQuery: String? = null,
    voiceAction: (@Composable () -> Unit)? = null,
    focusInput: Boolean = false,
    isBlocked: (String?, String?) -> Boolean = { _, _ -> false },
    viewer: ViewerRepository? = null,
    onSignIn: (() -> Unit)? = null,
    isOwnChannel: (channelId: String, ownerUserId: String?) -> Boolean = { _, _ -> false }
) {
    val context = LocalContext.current
    val history = remember(context) { SearchHistory(context) }
    val locale = currentLocale()
    val focus = LocalFocusManager.current
    val inputFocus = remember { FocusRequester() }
    LaunchedEffect(focusInput) {
        if (focusInput) inputFocus.requestFocus()
    }
    var recent by remember { mutableStateOf(history.read()) }
    var input by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf(if (initialCategory == null) "" else "video") }
    var filters by rememberSaveable { mutableStateOf(arrayListOf("", "", "", initialCategory.orEmpty(), "", "", "")) }
    var filtersOpen by rememberSaveable { mutableStateOf(false) }
    var channelLabel by rememberSaveable { mutableStateOf("") }
    // The search a topic of the empty results replaced (words, type, channel, then the filters), for Back; empty when none.
    var beforeTopic by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var categories by remember(repository) { mutableStateOf(emptyList<DiscoveryCategory>()) }
    LaunchedEffect(repository, filtersOpen) {
        if (filtersOpen && categories.isEmpty()) {
            try {
                categories = repository.discoveryCategories()
            } catch (_: net.alummahnow.core.bridge.CoreError) {
                categories = emptyList()
            }
        }
    }

    fun resetFilters(category: String = "") {
        filters = arrayListOf("", "", "", category, "", "", "")
        type = if (category.isEmpty()) "" else "video"
        channelLabel = ""
    }

    fun submit(text: String) {
        beforeTopic = arrayListOf()
        input = text.take(MAX_QUERY)
        submitted = input.trim()
        if (submitted.isNotBlank()) {
            recent = (listOf(submitted) + recent.filterNot { it.equals(submitted, ignoreCase = true) }).take(12)
            history.write(recent)
        }
        focus.clearFocus()
    }

    fun backFromTopic() {
        val saved = beforeTopic
        beforeTopic = arrayListOf()
        input = saved[0]
        submitted = saved[0]
        type = saved[1]
        channelLabel = saved[2]
        filters = ArrayList(saved.drop(3))
    }
    BackHandler(enabled = beforeTopic.isNotEmpty()) { backFromTopic() }

    LaunchedEffect(voiceQuery) {
        voiceQuery?.takeIf { it.isNotBlank() }?.let { submit(it) }
    }

    val query = DiscoveryQuery(
        text = submitted,
        type = if (type == "short") "video" else type.ifEmpty { null },
        format = "short".takeIf { type == "short" },
        duration = filters[0].ifEmpty { null }.takeIf { type.isEmpty() || type == "video" || type == "short" },
        date = filters[1].ifEmpty { null },
        language = filters[2].ifEmpty { null },
        category = filters[3].ifEmpty { null },
        verified = filters[4] == "true",
        channelId = filters[5].ifEmpty { null },
        sort = filters[6].ifEmpty { null }
    )
    val editing = input.trim() != submitted
    var suggestions by remember(input, editing) { mutableStateOf(emptyList<DiscoverySuggestion>()) }
    LaunchedEffect(repository, input, editing) {
        if (editing && input.isNotBlank()) {
            delay(250)
            suggestions = try {
                repository.discoverySuggestions(input)
            } catch (_: java.io.IOException) {
                emptyList()
            } catch (_: net.alummahnow.core.bridge.CoreError) {
                emptyList()
            }
        }
    }

    Surface(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    IconButton(onClick = { if (beforeTopic.isEmpty()) onBack() else backFromTopic() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.discovery_back))
                    }
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it.take(MAX_QUERY)
                        if (input.isBlank()) submitted = ""
                    },
                    modifier = Modifier.weight(1f).focusRequester(inputFocus),
                    label = { Text(stringResource(R.string.discovery_search)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit(input) })
                )
                IconButton(onClick = { submit(input) }) {
                    Icon(Icons.Filled.Search, stringResource(R.string.discovery_search))
                }
                voiceAction?.invoke()
            }
            SearchTypes(
                type,
                onType = {
                    type = it
                    if (it.isNotEmpty() && it != "video" && it != "short") {
                        filters = ArrayList(filters).apply { set(0, "") }
                    }
                },
                onFilters = { filtersOpen = !filtersOpen }
            )
            if (filtersOpen) {
                TextButton(onClick = { resetFilters() }) { Text(stringResource(R.string.discovery_reset_filters)) }
            }
            when {
                filtersOpen -> LazyColumn(Modifier.weight(1f)) {
                    item {
                        SearchFilters(
                            filters,
                            categories,
                            channelFilter = {
                                ChannelFilter(repository, channelLabel, isBlocked) { id, label ->
                                    filters = ArrayList(filters).apply { set(5, id) }
                                    channelLabel = label
                                }
                            }
                        ) { index, value ->
                            filters = ArrayList(filters).apply { set(index, value) }
                            if (index == 0 && value.isNotEmpty() && type != "short") type = "video"
                        }
                    }
                    item {
                        Button(onClick = { filtersOpen = false }) { Text(stringResource(R.string.discovery_done)) }
                    }
                }
                editing || !query.canSearch -> LazyColumn(Modifier.weight(1f)) {
                    val matching = recent.filter { it.contains(input.trim(), ignoreCase = true) }
                    if (matching.isNotEmpty()) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.discovery_recent), Modifier.weight(1f))
                                TextButton(onClick = {
                                    recent = emptyList()
                                    history.write(recent)
                                }) { Text(stringResource(R.string.discovery_clear_history)) }
                            }
                        }
                        items(matching) { term -> TextButton(onClick = { submit(term) }) { Text(term) } }
                    }
                    items(suggestions.filter { !isBlocked(it.id.takeIf { _ -> it.type == "channel" }, it.subtitle) }) { suggestion ->
                        val label = suggestion.titleLocalized[locale.language] ?: suggestion.text
                        TextButton(onClick = {
                            val id = suggestion.id
                            val category = suggestion.category
                            when {
                                id != null && suggestion.type in OPENABLE_TYPES -> onOpen(suggestion.type, id)
                                suggestion.type == "category" && category != null -> {
                                    filters = ArrayList(filters).apply { set(3, category) }
                                    type = "video"
                                    submit("")
                                }
                                else -> submit(label)
                            }
                        }) { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    }
                }
                else -> SearchResults(repository, query, onOpen, isBlocked, viewer, onSignIn, isOwnChannel) {
                    EmptySearch(
                        repository = repository,
                        query = submitted,
                        // The order (the last one) hides nothing, so on its own it is not a filter to clear.
                        filtered = type.isNotEmpty() || filters.dropLast(1).any { it.isNotEmpty() },
                        isBlocked = isBlocked,
                        onResetFilters = { resetFilters() },
                        onChannel = { onOpen("channel", it) },
                        // What the topic opens from Explore: its videos, with no words and no other filter.
                        onTopic = {
                            val searched = ArrayList(listOf(submitted, type, channelLabel) + filters)
                            resetFilters(category = it)
                            submit("")
                            beforeTopic = searched
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchTypes(selected: String, onType: (String) -> Unit, onFilters: () -> Unit) {
    BoxWithConstraints {
        val primaryCount = when {
            maxWidth >= 800.dp -> TYPE_OPTIONS.size
            maxWidth >= 600.dp -> 4
            maxWidth >= 320.dp -> 2
            else -> 1
        }
        val overflow = TYPE_OPTIONS.drop(primaryCount)
        var open by remember { mutableStateOf(false) }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                TextButton(onClick = onFilters) { Text(stringResource(R.string.discovery_filters)) }
            }
            items(TYPE_OPTIONS.take(primaryCount)) { (value, label) ->
                FilterChip(selected = selected == value, onClick = { onType(value) }, label = { Text(stringResource(label)) })
            }
            if (overflow.isNotEmpty()) {
                item {
                    Box {
                        FilterChip(
                            selected = overflow.any { it.first == selected },
                            onClick = { open = true },
                            label = {
                                val label = overflow.firstOrNull { it.first == selected }?.second ?: R.string.discovery_more_types
                                Text(stringResource(label))
                            }
                        )
                        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                            overflow.forEach { (value, label) ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(label)) },
                                    onClick = {
                                        onType(value)
                                        open = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchFilters(
    values: List<String>,
    categories: List<DiscoveryCategory>,
    channelFilter: @Composable () -> Unit,
    onChange: (Int, String) -> Unit
) {
    val language = currentLocale().language
    val activeCategories = categories.filter { !it.retired || it.value == values[3] }
    var categoriesOpen by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SearchOption(R.string.discovery_duration, values[0], DURATION_OPTIONS) { onChange(0, it) }
        SearchOption(R.string.discovery_date, values[1], DATE_OPTIONS) { onChange(1, it) }
        SearchOption(R.string.discovery_language, values[2], LANGUAGE_OPTIONS) { onChange(2, it) }
        if (activeCategories.isNotEmpty()) {
            val selected = activeCategories.firstOrNull { it.value == values[3] }
            Box {
                FilterChip(
                    selected = selected != null,
                    onClick = { categoriesOpen = true },
                    label = { Text(selected?.label?.get(language) ?: stringResource(R.string.discovery_category)) }
                )
                DropdownMenu(expanded = categoriesOpen, onDismissRequest = { categoriesOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.discovery_all)) },
                        onClick = {
                            onChange(3, "")
                            categoriesOpen = false
                        }
                    )
                    activeCategories.forEach { category ->
                        DropdownMenuItem(
                            text = { Text(category.label[language] ?: category.label["en"] ?: category.value) },
                            onClick = {
                                onChange(3, category.value)
                                categoriesOpen = false
                            }
                        )
                    }
                }
            }
        }
        FilterChip(
            selected = values[4] == "true",
            onClick = { onChange(4, if (values[4].isEmpty()) "true" else "") },
            label = { Text(stringResource(R.string.discovery_verified)) }
        )
        channelFilter()
        SearchOption(R.string.discovery_sort, values[6], SORT_OPTIONS, R.string.discovery_relevance) { onChange(6, it) }
    }
}

@Composable
private fun ChannelFilter(
    repository: CatalogRepository,
    selected: String,
    isBlocked: (String?, String?) -> Boolean,
    onSelect: (String, String) -> Unit
) {
    var open by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    var matches by remember(text, open) { mutableStateOf(emptyList<DiscoverySuggestion>()) }
    val language = currentLocale().language
    LaunchedEffect(repository, text, open) {
        if (open) {
            delay(250)
            matches = try {
                repository.discoveryChannelSuggestions(text)
            } catch (_: net.alummahnow.core.bridge.CoreError) {
                emptyList()
            }
        }
    }
    FilterChip(
        selected = selected.isNotEmpty(),
        onClick = { open = !open },
        label = { Text(selected.ifEmpty { stringResource(R.string.discovery_channel_filter) }) }
    )
    if (open) {
        OutlinedTextField(
            text,
            { text = it.take(100) },
            label = { Text(stringResource(R.string.discovery_pick_channel)) },
            singleLine = true
        )
        if (selected.isNotEmpty()) {
            TextButton(onClick = {
                onSelect("", "")
                open = false
            }) { Text(stringResource(R.string.discovery_all)) }
        }
        matches.forEach { match ->
            val id = match.id
            val label = match.titleLocalized[language] ?: match.text
            if (id != null && !isBlocked(id, label)) {
                TextButton(onClick = {
                    onSelect(id, label)
                    open = false
                }) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

@Composable
private fun SearchOption(
    label: Int,
    selected: String,
    options: List<Pair<String, Int>>,
    defaultLabel: Int = R.string.discovery_all,
    choose: (String) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    val valueLabel = options.firstOrNull { it.first == selected }?.second ?: defaultLabel
    Box {
        FilterChip(
            selected = selected.isNotEmpty(),
            onClick = { open = true },
            label = { Text(joinMeta(stringResource(label), stringResource(valueLabel))) }
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            itemsForMenu(listOf("" to defaultLabel) + options, choose) { open = false }
        }
    }
}

@Composable
private fun itemsForMenu(options: List<Pair<String, Int>>, choose: (String) -> Unit, dismiss: () -> Unit) {
    options.forEach { (value, label) ->
        DropdownMenuItem(
            text = { Text(stringResource(label)) },
            onClick = {
                choose(value)
                dismiss()
            }
        )
    }
}

@Composable
private fun SearchResults(
    repository: CatalogRepository,
    query: DiscoveryQuery,
    onOpen: (String, String) -> Unit,
    isBlocked: (String?, String?) -> Boolean,
    viewer: ViewerRepository?,
    onSignIn: (() -> Unit)?,
    isOwnChannel: (channelId: String, ownerUserId: String?) -> Boolean,
    nothingFound: @Composable () -> Unit
) {
    var hits by remember(query) { mutableStateOf(emptyList<DiscoveryHit>()) }
    var cursor by remember(query) { mutableStateOf<String?>(null) }
    var requestedCursor by remember(query) { mutableStateOf<String?>(null) }
    var attempt by remember(query) { mutableIntStateOf(0) }
    var loading by remember(query) { mutableStateOf(true) }
    var failed by remember(query) { mutableStateOf(false) }
    LaunchedEffect(repository, query, requestedCursor, attempt) {
        loading = true
        failed = false
        try {
            val page = repository.discoverySearch(query, requestedCursor)
            hits = (hits + page.results).distinctBy { it.type to it.id }
            cursor = page.nextCursor?.takeUnless { it == requestedCursor }
        } catch (_: net.alummahnow.core.bridge.CoreError) {
            failed = true
        } finally {
            loading = false
        }
    }
    val visible = hits.filter { hit ->
        val entity = hit.entity
        val channelId = if (hit.type == "channel") hit.id else entity?.channelId ?: hit.channel?.id
        val channelName = if (hit.type == "channel") entity?.name else entity?.channelName ?: hit.channel?.name
        entity != null && !anyBlocked(channelId, channelName, entity.collaborators, isBlocked)
    }
    val finished = !loading && !failed && cursor == null
    if (finished && visible.isEmpty()) {
        nothingFound()
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(280.dp),
        modifier = Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(visible, key = { "${it.type}:${it.id}" }) { hit ->
            val entity = requireNotNull(hit.entity)
            val kind = if (entity.isShort) "short" else hit.type
            Column {
                DiscoveryCard(entity, kind, hit.channel) { onOpen(kind, hit.id) }
                if (kind == "channel" && !isOwnChannel(hit.id, entity.userId)) {
                    ChannelSubscribeButton(hit.id, viewer, onSignIn)
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            when {
                loading -> CircularProgressIndicator(Modifier.padding(16.dp))
                failed -> Button(onClick = { attempt++ }) { Text(stringResource(R.string.discovery_retry)) }
                cursor != null -> Button(onClick = { requestedCursor = cursor }) { Text(stringResource(R.string.discovery_more)) }
            }
            Spacer(Modifier.size(16.dp))
        }
    }
}

private class SearchHistory(context: android.content.Context) {
    private val prefs = context.getSharedPreferences("viewer_search", android.content.Context.MODE_PRIVATE)

    fun read(): List<String> = runCatching {
        val values = JSONArray(prefs.getString("recent", "[]"))
        List(values.length()) { values.getString(it) }
    }.getOrDefault(emptyList())

    fun write(terms: List<String>) {
        prefs.edit().putString("recent", JSONArray(terms).toString()).apply()
    }
}

private const val MAX_QUERY = 200
private val OPENABLE_TYPES = setOf("video", "channel", "playlist")
private val TYPE_OPTIONS = listOf(
    "" to R.string.discovery_all,
    "video" to R.string.discovery_videos,
    "short" to R.string.discovery_shorts,
    "channel" to R.string.discovery_channels,
    "playlist" to R.string.discovery_playlists,
    "post" to R.string.discovery_posts
)
private val DURATION_OPTIONS = listOf(
    "short" to R.string.discovery_duration_short,
    "medium" to R.string.discovery_duration_medium,
    "long" to R.string.discovery_duration_long
)
private val DATE_OPTIONS = listOf(
    "hour" to R.string.discovery_hour,
    "today" to R.string.discovery_today,
    "week" to R.string.discovery_week,
    "month" to R.string.discovery_month,
    "year" to R.string.discovery_year
)
private val LANGUAGE_OPTIONS = listOf(
    "en" to R.string.discovery_english,
    "ar" to R.string.discovery_arabic,
    "ur" to R.string.discovery_urdu,
    "fr" to R.string.discovery_french
)
private val SORT_OPTIONS = listOf(
    "date" to R.string.discovery_today_newest,
    "popular" to R.string.discovery_popular
)
