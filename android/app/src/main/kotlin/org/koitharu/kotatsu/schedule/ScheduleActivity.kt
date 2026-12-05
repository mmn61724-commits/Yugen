package org.koitharu.kotatsu.schedule

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.koitharu.kotatsu.home.ui.model.HomeMode
import org.koitharu.kotatsu.metadata.SourceChooserActivity

/**
 * The anime shell: the sidebar with the source's own sections, and the screens that already have live data behind
 * them (weekly schedule, latest updates, the anime list, the two rankings).
 *
 * Everything shown here comes from the AnimeSlayer public feed the source app itself reads. Titles are kept exactly
 * as the source spells them, no air times are shown because the feed carries none, and sections without a usable
 * feed yet say "قريباً" instead of showing invented content.
 */
@AndroidEntryPoint
class ScheduleActivity : ComponentActivity() {

	private val viewModel: ShellViewModel by viewModels()

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		setContent {
			AnimeSlayerTheme {
				CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
					ShellScreen(
						viewModel = viewModel,
						onOpen = { item ->
							startActivity(
								SourceChooserActivity.intent(
									this@ScheduleActivity,
									item.name,
									HomeMode.ANIME,
									null,
								),
							)
						},
					)
				}
			}
		}
	}
}

// region theme

private val AnimeSlayerColors = darkColorScheme(
	primary = Color(0xFFF84235),
	onPrimary = Color.White,
	secondary = Color(0xFFF84235),
	onSecondary = Color.White,
	background = Color(0xFF121014),
	onBackground = Color(0xFFF1EEF3),
	surface = Color(0xFF121014),
	onSurface = Color(0xFFF1EEF3),
	surfaceVariant = Color(0xFF221F26),
	onSurfaceVariant = Color(0xFFA9A4B0),
)

@Composable
private fun AnimeSlayerTheme(content: @Composable () -> Unit) {
	MaterialTheme(
		colorScheme = AnimeSlayerColors,
		content = content,
	)
}

// endregion

// region navigation model

internal enum class ShellDestination(
	val label: String,
	val listType: String?,
) {
	Latest("اخر التحديثات", "latest_episodes"),
	AnimeList("لائحة الانمي", "anime_list"),
	Seasons("المواسم", null),
	TopGlobal("التقييم العالمي", "top_anime_mal"),
	TopArabic("التقييم العربي", "top_anime"),
	MyList("قائمتي", null),
	CustomList("القائمة المخصصة", null),
	Favorites("أنمياتي المفضلة", null),
	FavCharacters("شخصياتي المفضلة", null),
	History("اخر المشاهدات", null),
	Downloads("تحميلاتي", null),
	TopCharacters("الشخصيات الاكثر شعبية", null),
	Recommendations("التوصيات", null),
	Schedule("مواعيد نزول الحلقات", "schedule"),
	Settings("الاعدادات", null),
}

/** The sidebar exactly in the source app's order, with the same grouping. */
internal val drawerGroups: List<List<ShellDestination>> = listOf(
	listOf(ShellDestination.Latest, ShellDestination.AnimeList, ShellDestination.Seasons),
	listOf(ShellDestination.TopGlobal, ShellDestination.TopArabic),
	listOf(
		ShellDestination.MyList,
		ShellDestination.CustomList,
		ShellDestination.Favorites,
		ShellDestination.FavCharacters,
		ShellDestination.History,
		ShellDestination.Downloads,
	),
	listOf(ShellDestination.TopCharacters, ShellDestination.Recommendations, ShellDestination.Schedule),
	listOf(ShellDestination.Settings),
)

// endregion

// region models

internal data class AnimeItem(
	val id: String,
	val name: String,
	val coverUrl: String?,
	val rating: String?,
	val type: String?,
	val status: String?,
	val year: String?,
	val season: String?,
	val genres: String?,
	val episodeLabel: String?,
)

internal data class ScheduleDay(
	val dayKey: String,
	val label: String,
	val items: List<AnimeItem>,
)

internal sealed interface ShellUiState {
	data object Loading : ShellUiState
	data class Error(val message: String) : ShellUiState
	data object Placeholder : ShellUiState
	data class Items(
		val items: List<AnimeItem>,
		val endReached: Boolean,
		val loadingMore: Boolean,
	) : ShellUiState

	data class Week(val days: List<ScheduleDay>) : ShellUiState
}

// endregion

// region data

@Singleton
class AnimeSlayerRepository @Inject constructor() {

	fun fetchList(listType: String, offset: Int, limit: Int = PAGE_SIZE): List<AnimeItem> {
		val filter = JSONObject()
			.put("list_type", listType)
			.put("_limit", limit)
			.put("_offset", offset)
		val data = requestData(filter.toString()) ?: return emptyList()
		val result = ArrayList<AnimeItem>(limit)
		val keys = data.keys()
		while (keys.hasNext()) {
			val item = data.optJSONObject(keys.next()) ?: continue
			result += parseItem(item)
		}
		return result
	}

	fun fetchSchedule(): List<ScheduleDay> {
		val filter = JSONObject().put("list_type", "schedule")
		val data = requestData(filter.toString()) ?: return emptyList()
		return DAY_ORDER.mapNotNull { key ->
			val array = data.optJSONArray(key) ?: return@mapNotNull null
			val items = ArrayList<AnimeItem>(array.length())
			for (index in 0 until array.length()) {
				val item = array.optJSONObject(index) ?: continue
				items += parseItem(item)
			}
			if (items.isEmpty()) null else ScheduleDay(key, dayLabel(key), items)
		}
	}

	private fun parseItem(item: JSONObject): AnimeItem = AnimeItem(
		id = item.text("anime_id").orEmpty(),
		name = item.text("anime_name").orEmpty(),
		coverUrl = item.text("anime_cover_image_url"),
		rating = item.text("anime_rating"),
		type = item.text("anime_type"),
		status = item.text("anime_status"),
		year = item.text("anime_release_year"),
		season = item.text("anime_season"),
		genres = item.text("anime_genres"),
		episodeLabel = item.text("latest_episode_name"),
	)

	private fun requestData(filter: String): JSONObject? {
		val encoded = URLEncoder.encode(filter, "UTF-8")
		val connection = URL("$BASE_URL/animes/get-published-animes?json=$encoded")
			.openConnection() as HttpURLConnection
		connection.connectTimeout = 20_000
		connection.readTimeout = 30_000
		connection.requestMethod = "GET"
		connection.setRequestProperty("Accept", "application/json")
		connection.setRequestProperty("Client-Id", CLIENT_ID)
		connection.setRequestProperty("Client-Secret", CLIENT_SECRET)
		try {
			val code = connection.responseCode
			check(code in 200..299) { "HTTP $code" }
			val body = connection.inputStream.bufferedReader().use { it.readText() }
			return JSONObject(body).optJSONObject("response")?.optJSONObject("data")
		} finally {
			connection.disconnect()
		}
	}

	private companion object {

		const val BASE_URL = "https://anslayer.com/anime/public"

		// The source app's own public client credentials; the feed answers nothing without them.
		const val CLIENT_ID = "android-app2"
		const val CLIENT_SECRET = "7befba6263cc14c90d2f1d6da2c5cf9b251bfbbd"

		const val PAGE_SIZE = 25

		val DAY_ORDER = listOf(
			"Saturday",
			"Sunday",
			"Monday",
			"Tuesday",
			"Wednesday",
			"Thursday",
			"Friday",
		)
	}
}

// endregion

// region view model

@HiltViewModel
class ShellViewModel @Inject constructor(
	private val repository: AnimeSlayerRepository,
) : ViewModel() {

	private val _destination = MutableStateFlow(ShellDestination.Latest)
	val destination: StateFlow<ShellDestination> = _destination.asStateFlow()

	private val _state = MutableStateFlow<ShellUiState>(ShellUiState.Loading)
	val state: StateFlow<ShellUiState> = _state.asStateFlow()

	private val pages = HashMap<ShellDestination, MutableList<AnimeItem>>()
	private val finished = HashSet<ShellDestination>()
	private var week: List<ScheduleDay>? = null
	private var loadingMore = false

	init {
		select(ShellDestination.Latest)
	}

	fun select(destination: ShellDestination, force: Boolean = false) {
		_destination.value = destination
		val listType = destination.listType
		if (listType == null) {
			_state.value = ShellUiState.Placeholder
			return
		}
		if (destination == ShellDestination.Schedule) {
			loadSchedule(force)
			return
		}
		if (force) {
			pages.remove(destination)
			finished.remove(destination)
		}
		val cached = pages[destination]
		if (cached != null && cached.isNotEmpty()) {
			_state.value = ShellUiState.Items(cached.toList(), finished.contains(destination), false)
			return
		}
		loadPage(destination, offset = 0, append = false)
	}

	fun retry() {
		select(_destination.value, force = true)
	}

	fun loadMore() {
		val destination = _destination.value
		val listType = destination.listType ?: return
		if (destination == ShellDestination.Schedule || loadingMore) return
		if (finished.contains(destination)) return
		val current = pages[destination]?.toList().orEmpty()
		loadingMore = true
		_state.value = ShellUiState.Items(current, false, true)
		loadPage(destination, offset = current.size, append = true)
	}

	private fun loadPage(destination: ShellDestination, offset: Int, append: Boolean) {
		val listType = destination.listType ?: return
		viewModelScope.launch {
			if (!append) {
				_state.value = ShellUiState.Loading
			}
			val result = withContext(Dispatchers.IO) {
				runCatching { repository.fetchList(listType, offset) }
			}
			loadingMore = false
			result.fold(
				onSuccess = { items ->
					val list = pages.getOrPut(destination) { ArrayList() }
					if (append) {
						list += items
					} else {
						list.clear()
						list += items
					}
					if (items.size < PAGE_SIZE) {
						finished += destination
					}
					if (destination == _destination.value) {
						_state.value = ShellUiState.Items(list.toList(), finished.contains(destination), false)
					}
				},
				onFailure = { error ->
					if (destination == _destination.value) {
						_state.value = ShellUiState.Error(error.message ?: "تعذر تحميل البيانات")
					}
				},
			)
		}
	}

	private fun loadSchedule(force: Boolean) {
		val cached = week
		if (!force && cached != null && cached.isNotEmpty()) {
			_state.value = ShellUiState.Week(cached)
			return
		}
		viewModelScope.launch {
			_state.value = ShellUiState.Loading
			val result = withContext(Dispatchers.IO) {
				runCatching { repository.fetchSchedule() }
			}
			result.fold(
				onSuccess = { days ->
					week = days
					_state.value = if (days.isEmpty()) {
						ShellUiState.Error("لا توجد بيانات في الجدول")
					} else {
						ShellUiState.Week(days)
					}
				},
				onFailure = { error ->
					_state.value = ShellUiState.Error(error.message ?: "تعذر تحميل الجدول")
				},
			)
		}
	}

	private companion object {
		const val PAGE_SIZE = 25
	}
}

// endregion

// region screen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShellScreen(
	viewModel: ShellViewModel,
	onOpen: (AnimeItem) -> Unit,
) {
	val drawerState = rememberDrawerState(DrawerValue.Closed)
	val scope = rememberCoroutineScope()
	val destination by viewModel.destination.collectAsState()
	val state by viewModel.state.collectAsState()

	ModalNavigationDrawer(
		drawerState = drawerState,
		drawerContent = {
			ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surface) {
				DrawerContent(
					destination = destination,
					onSelect = { selected ->
						viewModel.select(selected)
						scope.launch { drawerState.close() }
					},
				)
			}
		},
	) {
		Scaffold(
			topBar = {
				TopAppBar(
					title = { Text(text = destination.label, fontWeight = FontWeight.SemiBold) },
					navigationIcon = {
						TextButton(onClick = { scope.launch { drawerState.open() } }) {
							Text(text = "القائمة")
						}
					},
					colors = TopAppBarDefaults.topAppBarColors(
						containerColor = MaterialTheme.colorScheme.surface,
					),
				)
			},
		) { padding ->
			Surface(
				modifier = Modifier.fillMaxSize().padding(padding),
				color = MaterialTheme.colorScheme.background,
			) {
				when (val current = state) {
					is ShellUiState.Loading -> CenteredBox {
						CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
					}

					is ShellUiState.Placeholder -> CenteredBox {
						Text(
							text = "قريباً",
							style = MaterialTheme.typography.titleMedium,
							color = MaterialTheme.colorScheme.onSurfaceVariant,
						)
					}

					is ShellUiState.Error -> CenteredBox {
						Column(horizontalAlignment = Alignment.CenterHorizontally) {
							Text(
								text = current.message,
								style = MaterialTheme.typography.bodyMedium,
								color = MaterialTheme.colorScheme.onSurfaceVariant,
								textAlign = TextAlign.Center,
							)
							TextButton(onClick = viewModel::retry) {
								Text(text = "إعادة المحاولة")
							}
						}
					}

					is ShellUiState.Items -> ItemGrid(
						state = current,
						onOpen = onOpen,
						onLoadMore = viewModel::loadMore,
					)

					is ShellUiState.Week -> WeekList(days = current.days, onOpen = onOpen)
				}
			}
		}
	}
}

@Composable
private fun DrawerContent(
	destination: ShellDestination,
	onSelect: (ShellDestination) -> Unit,
) {
	LazyColumn(contentPadding = PaddingValues(vertical = 12.dp)) {
		item {
			Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
				Text(
					text = "Yugen",
					style = MaterialTheme.typography.titleLarge,
					fontWeight = FontWeight.Bold,
					color = MaterialTheme.colorScheme.primary,
				)
			}
		}
		drawerGroups.forEachIndexed { index, group ->
			if (index > 0) {
				item {
					HorizontalDivider(
						modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
						color = MaterialTheme.colorScheme.surfaceVariant,
					)
				}
			}
			items(items = group, key = { it.name }) { entry ->
				NavigationDrawerItem(
					label = { Text(text = entry.label) },
					selected = entry == destination,
					onClick = { onSelect(entry) },
					modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
					colors = NavigationDrawerItemDefaults.colors(
						selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
						selectedTextColor = MaterialTheme.colorScheme.primary,
					),
				)
			}
		}
	}
}

@Composable
private fun CenteredBox(content: @Composable () -> Unit) {
	Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
		content()
	}
}

@Composable
private fun ItemGrid(
	state: ShellUiState.Items,
	onOpen: (AnimeItem) -> Unit,
	onLoadMore: () -> Unit,
) {
	LazyVerticalGrid(
		columns = GridCells.Fixed(3),
		contentPadding = PaddingValues(12.dp),
		horizontalArrangement = Arrangement.spacedBy(10.dp),
		verticalArrangement = Arrangement.spacedBy(14.dp),
		modifier = Modifier.fillMaxSize(),
	) {
		gridItems(items = state.items, key = { it.id.ifBlank { it.name } }) { item ->
			CoverCard(item = item, onOpen = onOpen)
		}
		if (!state.endReached) {
			item(span = { GridItemSpan(maxLineSpan) }) {
				Box(
					modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
					contentAlignment = Alignment.Center,
				) {
					if (state.loadingMore) {
						CircularProgressIndicator(modifier = Modifier.size(24.dp))
					} else {
						TextButton(onClick = onLoadMore) {
							Text(text = "تحميل المزيد")
						}
					}
				}
			}
		}
	}
}

@Composable
private fun CoverCard(item: AnimeItem, onOpen: (AnimeItem) -> Unit) {
	Column(modifier = Modifier.clickable { onOpen(item) }) {
		AsyncImage(
			model = item.coverUrl,
			contentDescription = item.name,
			contentScale = ContentScale.Crop,
			modifier = Modifier
				.fillMaxWidth()
				.aspectRatio(2f / 3f)
				.clip(RoundedCornerShape(10.dp))
				.background(MaterialTheme.colorScheme.surfaceVariant),
		)
		Spacer(modifier = Modifier.height(6.dp))
		Text(
			text = item.name,
			style = MaterialTheme.typography.bodySmall,
			maxLines = 2,
			overflow = TextOverflow.Ellipsis,
			color = MaterialTheme.colorScheme.onSurface,
		)
		val details = listOfNotNull(item.episodeLabel, item.rating?.let { "★ $it" }).joinToString(" · ")
		if (details.isNotEmpty()) {
			Text(
				text = details,
				style = MaterialTheme.typography.labelSmall,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				color = MaterialTheme.colorScheme.onSurfaceVariant,
			)
		}
	}
}

@Composable
private fun WeekList(days: List<ScheduleDay>, onOpen: (AnimeItem) -> Unit) {
	LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
		days.forEach { day ->
			item(key = day.dayKey) {
				DayHeader(label = day.label, count = day.items.size)
			}
			items(items = day.items, key = { day.dayKey + it.id }) { item ->
				ScheduleRow(item = item, onOpen = onOpen)
			}
		}
	}
}

@Composable
private fun DayHeader(label: String, count: Int) {
	Surface(
		color = MaterialTheme.colorScheme.surfaceVariant,
		modifier = Modifier.fillMaxWidth(),
	) {
		Row(
			modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			Text(
				text = label,
				style = MaterialTheme.typography.titleMedium,
				fontWeight = FontWeight.Bold,
				color = MaterialTheme.colorScheme.onSurface,
			)
			Spacer(modifier = Modifier.width(8.dp))
			Text(
				text = count.toString(),
				style = MaterialTheme.typography.labelMedium,
				color = MaterialTheme.colorScheme.onSurfaceVariant,
			)
		}
	}
}

@Composable
private fun ScheduleRow(item: AnimeItem, onOpen: (AnimeItem) -> Unit) {
	Row(
		modifier = Modifier
			.fillMaxWidth()
			.clickable { onOpen(item) }
			.padding(horizontal = 16.dp, vertical = 8.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		AsyncImage(
			model = item.coverUrl,
			contentDescription = item.name,
			contentScale = ContentScale.Crop,
			modifier = Modifier
				.size(width = 48.dp, height = 64.dp)
				.clip(RoundedCornerShape(8.dp))
				.background(MaterialTheme.colorScheme.surfaceVariant),
		)
		Spacer(modifier = Modifier.width(12.dp))
		Column(modifier = Modifier.weight(1f)) {
			Text(
				text = item.name,
				style = MaterialTheme.typography.bodyLarge,
				fontWeight = FontWeight.Medium,
				maxLines = 2,
				overflow = TextOverflow.Ellipsis,
			)
			val details = listOfNotNull(
				item.rating?.let { "★ $it" },
				item.type,
				item.year,
			).joinToString(" · ")
			if (details.isNotEmpty()) {
				Text(
					text = details,
					style = MaterialTheme.typography.bodySmall,
					color = MaterialTheme.colorScheme.onSurfaceVariant,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis,
				)
			}
		}
	}
}

// endregion

/** The feed sends empty strings and JSON nulls for absent fields; both mean "no value" here. */
private fun JSONObject.text(key: String): String? = optString(key).takeIf { it.isNotBlank() && it != "null" }

private fun dayLabel(key: String): String = when (key) {
	"Saturday" -> "السبت"
	"Sunday" -> "الأحد"
	"Monday" -> "الإثنين"
	"Tuesday" -> "الثلاثاء"
	"Wednesday" -> "الأربعاء"
	"Thursday" -> "الخميس"
	"Friday" -> "الجمعة"
	else -> key
}
