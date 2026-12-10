package com.lagradost.quicknovel.ui.history

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController

class HistoryFragment : Fragment() {

    private val viewModel: HistoryViewModel by viewModels()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        return ComposeView(requireContext()).apply {
            background = null
            setContent {
                HistoryScreen(
                    viewModel = viewModel,
                    onBack = {
                        try {
                            findNavController().popBackStack()
                        } catch (_: Exception) {
                            requireActivity().onBackPressedDispatcher.onBackPressed()
                        }
                    }
                )
            }
        }
    }
}