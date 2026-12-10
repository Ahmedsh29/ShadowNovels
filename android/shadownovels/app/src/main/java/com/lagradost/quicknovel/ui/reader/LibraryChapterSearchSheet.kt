package com.lagradost.quicknovel.ui.reader

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.shadowsync.ShadowSync
import com.lagradost.quicknovel.ui.theme.QuickNovelTheme
import com.lagradost.quicknovel.ui.theme.glassCard
import kotlinx.coroutines.delay

class LibraryChapterSearchSheet : BottomSheetDialogFragment() {
    var onResultSelected: ((ShadowSync.ChapterHit) -> Unit)? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                QuickNovelTheme {
                    LibraryChapterSearchCompose(
                        onResult = { hit ->
                            onResultSelected?.invoke(hit)
                            dismiss()
                        }
                    )
                }
            }
        }.also { view ->
            view.setViewTreeLifecycleOwner(viewLifecycleOwner)
            view.setViewTreeViewModelStoreOwner(this)
            view.setViewTreeSavedStateRegistryOwner(this)
        }
    }

    override fun getTheme(): Int = R.style.BottomSheetDrawerTheme
}

@Composable
fun LibraryChapterSearchCompose(onResult: (ShadowSync.ChapterHit) -> Unit) {
    val context = LocalContext.current
    val syncReady = remember(context) {
        ShadowSync.isEnabled(context) && ShadowSync.pcUrl(context).isNotBlank()
    }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ShadowSync.ChapterHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        val q = query.trim()
        if (!syncReady || q.length < 2) {
            results = emptyList()
            searched = false
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(400)
        results = ShadowSync.searchChapters(context, q)
        searching = false
        searched = true
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.75f)
            .padding(16.dp)
    ) {
        Box(
            modifier = Modifier
                .width(40.dp)
                .height(4.dp)
                .align(Alignment.CenterHorizontally)
                .glassCard(shape = RoundedCornerShape(12.dp))
        )
        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Search chapters in library",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 12.dp)
        )

        if (!syncReady) {
            Text(
                text = "Enable PC sync in Settings → PC sync to search chapters across your library.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 15.sp,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else {
            TextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Chapter title, e.g. 2703", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_baseline_search_24),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_sharp_clear_24),
                                contentDescription = "Clear",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .glassCard(shape = MaterialTheme.shapes.extraLarge)
                    .padding(horizontal = 4.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            when {
                searching -> Text(
                    text = "Searching…",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp
                )
                searched && results.isEmpty() && query.trim().length >= 2 -> Text(
                    text = "No chapters match.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(results, key = { "${it.id}:${it.href}:${it.chapter}" }) { hit ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .glassCard(shape = MaterialTheme.shapes.extraLarge)
                            .clickable { onResult(hit) }
                            .padding(16.dp)
                    ) {
                        Column {
                            Text(
                                text = hit.chapter,
                                fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = hit.bookTitle,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
