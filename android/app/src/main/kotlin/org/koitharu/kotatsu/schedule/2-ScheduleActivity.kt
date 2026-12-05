package org.koitharu.kotatsu.schedule

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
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
import org.koitharu.kotatsu.settings.compose.DropSauceTheme

/**
 * Weekly release schedule, grouped by weekday.
 *
 * The data is the AnimeSlayer schedule feed, the same one the AnimeSlayer app itself reads. It gives a weekday
 * bucket per airing title with the name, cover, rating and status the source publishes. It carries no air time,
 * so none is shown. Titles are kept exactly as the source spells them.
 */
@AndroidEntryPoint
class ScheduleActivity : ComponentActivity() {

	private val viewModel: ScheduleViewModel by viewModels()

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		setContent {
			DropSauceTheme {
				ScheduleScreen(
					viewModel = viewModel,
					onBack = { finish() },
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

internal data class ScheduleItem(
	val id: String,
	val name: String,
	val coverUrl: String?,
	val rating: String?,
	val status: String?,
	val type: String?,
	val year: String?,
	val season: String?,
)

internal data class ScheduleDay(
	val dayKey: String,
	val label: String,
	val items: List<ScheduleItem>,
)

internal sealed interface ScheduleState {
	data object Loading : ScheduleState
	data class Error(val message: String) : ScheduleState
	data class Content(val days: List<ScheduleDay>) : ScheduleState
}

@Singleton
class ScheduleRepository @Inject constructor(@ApplicationContext private val context: Context) {

	private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

	fun cachedJson(): String? = prefs.getString(KEY_CACHE, null)

	fun isCacheFresh(): Boolean = System.currentTimeMillis() - prefs.getLong(KEY_TIME, 0L) < CACHE_TTL_MS

	fun saveCache(json: String) {
		prefs.edit()
			.putString(KEY_CACHE, json)
			.putLong(KEY_TIME, System.currentTimeMillis())
			.apply()
	}

	fun fetchScheduleJson(): String {
		val filter = URLEncoder.encode("{\"list_type\":\"schedule\"}", "UTF-8")
		val connection = (URL("$BASE_URL/animes/get-published-animes?json=$filter").openConnection() as HttpURLConnection)
		connection.connectTimeout = 20_000
		connection.readTimeout = 30_000
		connection.requestMethod = "GET"
		connection.setRequestProperty("Accept", "application/json")
		connection.setRequestProperty("Client-Id", CLIENT_ID)
		connection.setRequestProperty("Client-Secret", CLIENT_SECRET)
		connection.setRequestProperty("User-Agent", "okhttp/4.12.0")
		try {
			val code = connection.responseCode
			check(code in 200..299) { "HTTP $code" }
			return connection.inputStream.bufferedReader().use { it.readText() }
		} finally {
			connection.disconnect()
		}
	}

	fun parseSchedule(json: String): List<ScheduleDay> {
		val data = JSONObject(json).optJSONObject("response")?.optJSONObject("data") ?: return emptyList()
		return DAY_ORDER.mapNotNull { key ->
			val array = data.optJSONArray(key) ?: return@mapNotNull null
			val items = ArrayList<ScheduleItem>(array.length())
			for (index in 0 until array.length()) {
				val obj = array.optJSONObject(index) ?: continue
				items += ScheduleItem(
					id = obj.optString("anime_id"),
					name = obj.optString("anime_name"),
					coverUrl = obj.optString("anime_cover_image_url").takeIf { it.isNotBlank() },
					rating = obj.optString("anime_rating").takeIf { it.isNotBlank() },
					status = obj.optString("anime_status").takeIf { it.isNotBlank() },
					type = obj.optString("anime_type").takeIf { it.isNotBlank() },
					year = obj.optString("anime_release_year").takeIf { it.isNotBlank() },
					season = obj.optString("anime_season").takeIf { it.isNotBlank() },
				)
			}
			if (items.isEmpty()) null else ScheduleDay(key, dayLabel(key), items)
		}
	}

	private companion object {

		const val BASE_URL = "https://anslayer.com/anime/public"

		// The source app's own public client credentials; the feed answers nothing without them.
		const val CLIENT_ID = "android-app2"
		const val CLIENT_SECRET = "7befba6263cc14c90d2f1d6da2c5cf9b251bfbbd"

		const val PREFS_NAME = "schedule_cache"
		const val KEY_CACHE = "schedule_json"
		const val KEY_TIME = "schedule_time"
		const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L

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

@HiltViewModel
class ScheduleViewModel @Inject constructor(
	private val repository: ScheduleRepository,
) : ViewModel() {

	private val mutableState = MutableStateFlow<ScheduleState>(ScheduleState.Loading)
	val state: StateFlow<ScheduleState> = mutableState.asStateFlow()

	init {
		load(force = false)
	}

	fun load(force: Boolean) {
		viewModelScope.launch {
			val cached = repository.cachedJson()
			if (!force && cached != null && repository.isCacheFresh()) {
				val days = runCatching { repository.parseSchedule(cached) }.getOrDefault(emptyList())
				if (days.isNotEmpty()) {
					mutableState.value = ScheduleState.Content(days)
					return@launch
				}
			}
			mutableState.value = ScheduleState.Loading
			mutableState.value = withContext(Dispatchers.IO) {
				runCatching {
					val json = repository.fetchScheduleJson()
					val days = repository.parseSchedule(json)
					if (days.isNotEmpty()) {
						repository.saveCache(json)
					}
					days
				}.fold(
					onSuccess = { days ->
						if (days.isEmpty()) ScheduleState.Error("لا توجد بيانات في الجدول") else ScheduleState.Content(days)
					},
					onFailure = { error ->
						ScheduleState.Error(error.message ?: "تعذر تحميل الجدول")
					},
				)
			}
		}
	}
}

@Composable
private fun ScheduleScreen(
	viewModel: ScheduleViewModel,
	onBack: () -> Unit,
	onOpen: (ScheduleItem) -> Unit,
) {
	val state by viewModel.state.collectAsState()
	Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
		Column(modifier = Modifier.fillMaxSize()) {
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
				verticalAlignment = Alignment.CenterVertically,
			) {
				TextButton(onClick = onBack) {
					Text(text = "رجوع")
				}
				Spacer(modifier = Modifier.width(4.dp))
				Text(
					text = "جدول الإصدارات",
					style = MaterialTheme.typography.titleLarge,
					fontWeight = FontWeight.SemiBold,
				)
			}
			when (val current = state) {
				is ScheduleState.Loading -> {
					Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
						CircularProgressIndicator()
					}
				}

				is ScheduleState.Error -> {
					Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
						Column(horizontalAlignment = Alignment.CenterHorizontally) {
							Text(
								text = current.message,
								style = MaterialTheme.typography.bodyMedium,
								color = MaterialTheme.colorScheme.onSurfaceVariant,
							)
							TextButton(onClick = { viewModel.load(force = true) }) {
								Text(text = "إعادة المحاولة")
							}
						}
					}
				}

				is ScheduleState.Content -> {
					LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
						current.days.forEach { day ->
							item(key = day.dayKey) {
								DayHeader(label = day.label, count = day.items.size)
							}
							items(items = day.items, key = { day.dayKey + it.id }) { item ->
								ScheduleRow(item = item, onOpen = onOpen)
							}
						}
					}
				}
			}
		}
	}
}

@Composable
private fun DayHeader(label: String, count: Int) {
	Surface(
		color = MaterialTheme.colorScheme.surfaceContainerHighest,
		modifier = Modifier.fillMaxWidth(),
	) {
		Row(
			modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			Text(
				text = label,
				style = MaterialTheme.typography.titleMedium,
				fontWeight = FontWeight.Bold,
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
private fun ScheduleRow(item: ScheduleItem, onOpen: (ScheduleItem) -> Unit) {
	Row(
		modifier = Modifier
			.fillMaxWidth()
			.clickable { onOpen(item) }
			.padding(horizontal = 16.dp, vertical = 8.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		AsyncImage(
			model = item.coverUrl,
			contentDescription = null,
			contentScale = ContentScale.Crop,
			modifier = Modifier
				.size(width = 48.dp, height = 64.dp)
				.clip(RoundedCornerShape(8.dp))
				.background(MaterialTheme.colorScheme.surfaceContainerHigh),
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
				item.status?.let { statusLabel(it) },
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

private fun statusLabel(status: String): String = when (status) {
	"Currently Airing" -> "يُعرض حالياً"
	"Finished Airing" -> "انتهى عرضه"
	"Not yet aired" -> "لم يُعرض بعد"
	else -> status
}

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
