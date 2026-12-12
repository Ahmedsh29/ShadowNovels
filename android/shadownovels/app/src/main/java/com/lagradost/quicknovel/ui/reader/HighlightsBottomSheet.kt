package com.lagradost.quicknovel.ui.reader

import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Toast
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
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
import androidx.compose.ui.platform.LocalContext
import com.lagradost.quicknovel.shadowsync.HighlightExport
import com.lagradost.quicknovel.shadowsync.HighlightSync
import com.lagradost.quicknovel.ui.theme.QuickNovelTheme
import com.lagradost.quicknovel.ui.theme.glassCard

class HighlightsBottomSheet : BottomSheetDialogFragment() {
    var highlights: List<HighlightSync.HighlightRec> = emptyList()
    var onOpenHighlight: ((HighlightSync.HighlightRec) -> Unit)? = null
    var onDeleteHighlight: ((HighlightSync.HighlightRec) -> Unit)? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                QuickNovelTheme {
                    HighlightsCompose(
                        initial = highlights,
                        onOpen = { rec ->
                            onOpenHighlight?.invoke(rec)
                            dismiss()
                        },
                        onDelete = { rec -> onDeleteHighlight?.invoke(rec) }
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
fun HighlightsCompose(
    initial: List<HighlightSync.HighlightRec>,
    onOpen: (HighlightSync.HighlightRec) -> Unit,
    onDelete: (HighlightSync.HighlightRec) -> Unit,
) {
    val context = LocalContext.current
    var items by remember { mutableStateOf(initial) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.75f)
            .background(
                MaterialTheme.colorScheme.surface,
                RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
            )
            .padding(16.dp)
    ) {
        Box(
            modifier = Modifier
                .width(40.dp)
                .height(4.dp)
                .align(Alignment.CenterHorizontally)
                .glassCard(shape = RoundedCornerShape(2.dp))
        )
        Spacer(modifier = Modifier.height(16.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Highlights",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).padding(bottom = 12.dp)
            )
            TextButton(
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                onClick = {
                if (!HighlightExport.hasLiveHighlights(items)) {
                    Toast.makeText(context, "No highlights to export", Toast.LENGTH_SHORT).show()
                } else {
                    val bookName = items.firstOrNull()?.name?.ifBlank { null } ?: "Highlights"
                    HighlightExport.shareMarkdown(
                        context,
                        HighlightExport.highlightsToMarkdown(items, bookName)
                    )
                }
            }) {
                Text("Export")
            }
        }

        if (items.isEmpty()) {
            Text(
                text = "No highlights yet. Select text while reading and choose Highlight.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 15.sp,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(items, key = { it.id }) { rec ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .glassCard(shape = MaterialTheme.shapes.extraLarge)
                            .clickable { onOpen(rec) }
                            .padding(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rec.text,
                                    fontSize = 16.sp,
                                    maxLines = 4,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = chapterLabel(rec),
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = {
                                items = items.filter { it.id != rec.id }
                                onDelete(rec)
                            }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_baseline_delete_outline_24),
                                    contentDescription = "Delete highlight",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun chapterLabel(rec: HighlightSync.HighlightRec): String = when {
    rec.chapterIndex != null -> "Chapter ${rec.chapterIndex + 1}"
    !rec.chapterHref.isNullOrBlank() -> rec.chapterHref.substringAfterLast('/').substringBeforeLast('.')
    else -> ""
}
