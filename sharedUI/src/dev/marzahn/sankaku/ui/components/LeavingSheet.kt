package dev.marzahn.sankaku.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeavingSheet(
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
  content: @Composable SheetExit.() -> Unit,
) {
  val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
  val scope = rememberCoroutineScope()
  val dismiss by rememberUpdatedState(onDismiss)
  val exit = remember(sheet, scope) { SheetExit(sheet, scope) { dismiss() } }
  ModalBottomSheet(onDismiss, modifier, sheet, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { exit.content() }
  }
}
