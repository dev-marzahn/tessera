package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.google.fonts.icons.arrow_back
import com.google.fonts.icons.close

@Composable
internal fun FindField(query: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    IconButton(onClick = onClose) { Icon(arrow_back, contentDescription = "Close find") }
    val clear = @Composable { IconButton(onClick = { onQuery("") }) { Icon(close, contentDescription = "Clear") } }
    FindTextField(
      query,
      onQuery,
      MaterialTheme.colorScheme.surfaceContainerHigh,
      Modifier.weight(1f),
      trailingIcon = clear.takeIf { query.isNotEmpty() },
    )
  }
}

@Composable
internal fun FindTextField(
  query: String,
  onQuery: (String) -> Unit,
  ground: Color,
  modifier: Modifier,
  trailingIcon: (@Composable () -> Unit)? = null,
) {
  val focus = remember { FocusRequester() }
  LaunchedEffect(Unit) { focus.requestFocus() }
  TextField(
    value = query,
    onValueChange = onQuery,
    singleLine = true,
    placeholder = { Text("Find by title or tag") },
    trailingIcon = trailingIcon,
    colors = TextFieldDefaults.colors(
      focusedContainerColor = ground,
      unfocusedContainerColor = ground,
      focusedIndicatorColor = Color.Transparent,
      unfocusedIndicatorColor = Color.Transparent,
    ),
    shape = RoundedCornerShape(28.dp),
    modifier = modifier.focusRequester(focus),
  )
}
