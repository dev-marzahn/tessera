package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.fonts.icons.schedule

internal const val LATER_LABEL = "Later"
internal const val LATER_MARK_TAG = "later mark"
private const val SUBTITLE_SEPARATOR = " · "
private const val LATER_MARK_ID = "later-clock"
private val LATER_ICON_SIZE = 16.sp
private val LATER_ICON_GAP = 3.dp

internal sealed interface QueueSubtitle {
  val text: String
  val spoken: String

  data class Plain(override val text: String) : QueueSubtitle {
    override val spoken: String get() = text
  }

  data class Kept(
    val later: Boolean,
    val book: Boolean,
    val from: String?,
    val seen: Boolean,
    val tail: List<String> = emptyList(),
  ) : QueueSubtitle {
    init {
      require(!later || !seen)
    }

    private val qualifiers: List<String>
      get() = buildList {
        if (seen) add("seen")
        addAll(tail)
      }

    private val visualSubject: String
      get() {
        val noun = when {
          from != null && book -> "book from $from"
          from != null -> return "from $from"
          book -> "kept book"
          else -> "kept"
        }
        return if (later) noun else noun.replaceFirstChar(Char::uppercaseChar)
      }

    private val spokenSubject: String
      get() {
        val kind = if (book) "kept book" else "kept"
        return if (from != null) "$kind from $from" else kind
      }

    val rest: List<String> get() = listOf(visualSubject) + qualifiers

    val parts: List<String> get() = if (later) listOf(LATER_LABEL) + rest else rest

    override val text: String
      get() = parts.joinToString(SUBTITLE_SEPARATOR)

    override val spoken: String
      get() = ((if (later) listOf(LATER_LABEL) else emptyList()) + spokenSubject + qualifiers).joinToString(", ")
  }
}

@Composable
internal fun QueueSubtitleText(
  subtitle: QueueSubtitle,
  maxLines: Int,
  modifier: Modifier = Modifier,
) {
  val colors = MaterialTheme.colorScheme
  if (subtitle !is QueueSubtitle.Kept || !subtitle.later) {
    Text(
      subtitle.text,
      style = MaterialTheme.typography.bodySmall,
      color = colors.onSurfaceVariant,
      maxLines = maxLines,
      overflow = TextOverflow.Ellipsis,
      modifier = modifier,
    )
    return
  }
  val density = LocalDensity.current
  val iconSizeDp = with(density) { LATER_ICON_SIZE.toDp() }
  val placeholderWidth = with(density) { (iconSizeDp + LATER_ICON_GAP).toSp() }
  val primary = colors.primary
  val inlineContent = remember(primary, placeholderWidth, iconSizeDp) {
    mapOf(
      LATER_MARK_ID to InlineTextContent(
        Placeholder(
          width = placeholderWidth,
          height = LATER_ICON_SIZE,
          placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
        ),
      ) {
        Box(Modifier.fillMaxSize().padding(end = LATER_ICON_GAP), contentAlignment = Alignment.CenterStart) {
          Icon(
            schedule,
            contentDescription = null,
            tint = primary,
            modifier = Modifier.size(iconSizeDp).testTag(LATER_MARK_TAG),
          )
        }
      },
    )
  }
  val parts = subtitle.parts
  val annotated = remember(parts, primary) {
    buildAnnotatedString {
      appendInlineContent(LATER_MARK_ID, "\uFFFD")
      parts.forEachIndexed { index, part ->
        if (index > 0) append(SUBTITLE_SEPARATOR)
        if (index == 0) {
          withStyle(SpanStyle(color = primary, fontWeight = FontWeight.Medium)) {
            append(part)
          }
        } else {
          append(part)
        }
      }
    }
  }
  Text(
    annotated,
    inlineContent = inlineContent,
    style = MaterialTheme.typography.bodySmall,
    color = colors.onSurfaceVariant,
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
    modifier = modifier,
  )
}
