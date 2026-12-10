package com.lagradost.quicknovel.ui.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.crossfade
import com.lagradost.quicknovel.HomePageList
import com.lagradost.quicknovel.MainAPI
import com.lagradost.quicknovel.OnGoingSearch
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.SearchResponse
import com.lagradost.quicknovel.mvvm.Resource
import com.lagradost.quicknovel.ui.home.HomeViewModel
import com.lagradost.quicknovel.ui.theme.glassCard
import com.lagradost.quicknovel.ui.theme.rememberImageRequest
private val iconCache = HashMap<String, Int>()

fun resolveIcon(context: android.content.Context, providerName: String): Int {
    return iconCache.getOrPut(providerName) {
        val name = providerName.lowercase().replace(" ", "_")
        if (name.contains("wuxiabox")) {
            val id = context.resources.getIdentifier("icon_wuxiabox", "drawable", context.packageName)
            if (id != 0) return@getOrPut id
        }
        
        var id = context.resources.getIdentifier("icon_$name", "drawable", context.packageName)
        if (id == 0) id = context.resources.getIdentifier(name, "drawable", context.packageName)
        if (id == 0) id = context.resources.getIdentifier("${name}icon", "drawable", context.packageName)
        id
    }
}

@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    homeViewModel: HomeViewModel,
    onOpenProviders: () -> Unit,
    onBookClick: (SearchResponse) -> Unit,
    onBookLongClick: (SearchResponse) -> Unit,
    onProviderClick: (String) -> Unit,
    onAdvancedProviderMoreClick: (HomePageList) -> Unit,
) {
    val context = LocalContext.current
    val searchResponse by viewModel.searchResponse.observeAsState()
    val currentSearch by viewModel.currentSearch.observeAsState()
    val homeApis by homeViewModel.homeApis.observeAsState(emptyList())

    val settingsManager = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    val isAdvancedSearch by remember { mutableStateOf(settingsManager.getBoolean("advanced_search", true)) }

    var searchQuery by rememberSaveable { mutableStateOf(viewModel.lastSearchQuery) }
    var isProviderGrid by rememberSaveable { mutableStateOf(false) }

    val hasResults = searchResponse != null || currentSearch != null

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            PremiumSearchBar(
                query = searchQuery,
                onQueryChange = { newQuery ->
                    searchQuery = newQuery
                    if (newQuery.isEmpty()) {
                        viewModel.clearSearch()
                    }
                },
                onSearch = { query ->
                    viewModel.search(query)
                },
                onClear = {
                    searchQuery = ""
                    viewModel.clearSearch()
                },
                onFilterClick = onOpenProviders,
                isLoading = searchResponse is Resource.Loading,
                isProviderGrid = isProviderGrid,
                onToggleProviderGrid = { isProviderGrid = !isProviderGrid },
                showGridToggle = !hasResults
            )

            if (!hasResults) {
                HomeProvidersGrid(
                    apis = homeApis,
                    isGrid = isProviderGrid,
                    onProviderClick = onProviderClick
                )
            } else {
                if (isAdvancedSearch) {
                    currentSearch?.let { list ->
                        val validList = list.map {
                            HomePageList(
                                it.apiName,
                                if (it.data is Resource.Success) it.data.value else emptyList()
                            )
                        }
                        AdvancedSearchLayout(
                            providers = validList,
                            onBookClick = onBookClick,
                            onBookLongClick = onBookLongClick,
                            onMoreClick = onAdvancedProviderMoreClick
                        )
                    }
                } else {
                    searchResponse?.let { res ->
                        if (res is Resource.Success) {
                            StandardSearchLayout(
                                results = res.value,
                                onBookClick = onBookClick,
                                onBookLongClick = onBookLongClick
                            )
                        }
                    }
                }
            }
        }
    }
}

