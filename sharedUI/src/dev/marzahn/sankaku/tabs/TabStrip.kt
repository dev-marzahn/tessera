package dev.marzahn.sankaku.tabs

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.selectableGroup
import androidx.compose.ui.semantics.selected
import dev.marzahn.sankaku.ui.Messages
import dev.marzahn.sankaku.ui.components.ButtonHint
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.scrollableArea
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.stateDescription
import dev.marzahn.sankaku.queue.SeenStore
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import com.google.fonts.icons.add
import com.google.fonts.icons.close
import com.google.fonts.icons.favorite_filled
import com.google.fonts.icons.grid_view
import com.google.fonts.icons.image
import com.google.fonts.icons.more_vert
import com.google.fonts.icons.menu_book
import dev.marzahn.sankaku.isBooks
import dev.marzahn.sankaku.Route
import dev.marzahn.sankaku.data.Variant
import dev.marzahn.sankaku.images.PostImage
import dev.marzahn.sankaku.images.cachedPostImageRequest
import dev.marzahn.sankaku.ui.components.GroupedMenu
import dev.marzahn.sankaku.ui.components.KbdBadge
import dev.marzahn.sankaku.ui.components.MenuAction
import dev.marzahn.sankaku.ui.components.MenuGroup
import dev.marzahn.sankaku.ui.components.ReopenTabBadge
import dev.marzahn.sankaku.ui.components.Shortcuts
import dev.marzahn.sankaku.ui.components.rememberPulse
import dev.marzahn.sankaku.ui.openOnClick
import kotlinx.coroutines.delay
import org.koin.compose.koinInject
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

private val TabShape = RoundedCornerShape(8.dp)

private val WheelStep = 10.dp

@Composable
fun TabStrip(
  modifier: Modifier = Modifier,
  controller: TabsController = koinInject(),
  clearViewed: ClearViewed = koinInject(),
  tabPosts: TabPosts = koinInject(),
  seen: SeenStore? = null,
  onNewTab: () -> Unit = {},
  onShowAll: (() -> Unit)? = null,
  onShortcuts: (() -> Unit)? = null,
  messages: Messages = remember { Messages() },
) {
  val tabs by controller.tabs.collectAsStateWithLifecycle()
  val seenSince = rememberSeenSinceKept(seen)
  val blocks by remember(tabs) { derivedStateOf { stripBlocks(tabs) } }
  val tones = blockTones()
  val active by controller.active.collectAsStateWithLifecycle()
  val posts by tabPosts.rememberOpenPosts(controller, tabs)
  var available by remember { mutableIntStateOf(0) }
  val countSlot = countSlotWidth(widest = tabs.size)
  val density = LocalDensity.current
  val layout = remember(tabs, blocks, available, countSlot, density) {
    val stripTabs = tabs.mapIndexed { index, tab -> StripTab(tab.id, blocks[index].startsBlock) }
    density.fitStrip(stripTabs, available, countSlot)
  }
  val scope = rememberCoroutineScope()
  val scroll = remember { TabStripScroll(scope) }
  val strip = remember(layout) { scroll.shown.carriedOverTo(layout, active) }
  SideEffect { scroll.show(strip) }
  LaunchedEffect(active, active in layout, available) { scroll.reveal(active) }

  val activeFocus = remember { FocusRequester() }
  var lastFocused by remember { mutableStateOf<TabId?>(null) }
  val composed by remember(strip, active) {
    derivedStateOf { layout.composed(strip.scrolled, focusable = setOfNotNull(active, lastFocused)) }
  }
  val hidden by remember(strip) { derivedStateOf { layout.hiddenCounts(strip.scrolled) } }
  val drag = rememberDraggableState { delta -> scroll.scrollByHand(-delta) }
  val closed by controller.closed.collectAsStateWithLifecycle()
  var pulse by remember { mutableStateOf<Pulse?>(null) }
  LaunchedEffect(controller) { controller.reopened.collect { pulse = Pulse(it) } }
  val swell = rememberPulse(pulse, PULSE_SCALE)
  val twins by rememberTwinSuffixes(tabs)

  Row(
    modifier.fillMaxWidth().padding(end = 8.dp, top = 4.dp, bottom = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Row(
      Modifier
        .weight(1f, fill = false)
        .layout { measurable, constraints ->
          available = constraints.maxWidth
          measurable.measure(constraints).run { layout(width, height) { place(0, 0) } }
        },
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (layout.overflows) HiddenCountSlot(hidden.before, before = true, countSlot, onShowAll)
      PlacedTabs(
        strip,
        composed,
        Modifier
          .weight(1f, fill = false)
          .testTag(TABS_VIEWPORT_TAG)
          .scrollsStrip(scroll, drag)
          .padding(vertical = 4.dp)
          .focusProperties { onEnter = { if (requestedFocusDirection.isTabKey) activeFocus.requestFocus() } }
          .focusGroup()
          .semantics { selectableGroup() },
      ) { index ->
        val tab = tabs[index]
        val block = blocks[index]
        val selected = tab.id == active
        Tab(
          tab,
          twins[index],
          selected = selected,
          favourited = (tab.top as? Route.Post)?.let { posts[it.id]?.favourited } == true,
          controller,
          swell = { if (pulse?.tabs?.contains(tab.id) == true) swell.value else 1f },
          onFocused = { lastFocused = tab.id },
          seen = tab.kind.isKept && !tab.later && seenSince?.invoke(tab) == true,
          underline = tones[block.block % tones.size].takeIf { block.underlined },
          joinsNext = block.joinsNext,
          modifier = if (selected) Modifier.focusRequester(activeFocus) else Modifier,
        )
      }
      if (layout.overflows) HiddenCountSlot(hidden.after, before = false, countSlot, onShowAll)
    }
    ReopenTabBadge(canReopen = closed.isNotEmpty(), onReopen = { controller.reopenClosedSaying(messages) }) {
      ButtonHint(NEW_TAB_LABEL) {
        IconButton(onClick = onNewTab) {
          Icon(add, contentDescription = NEW_TAB_LABEL)
        }
      }
    }
    StripMenu(
      viewed = { clearViewed.liveStatus()?.count ?: 0 },
      onClearViewed = { clearViewed() },
      onShortcuts = onShortcuts,
    )
  }
}

private fun Modifier.scrollsStrip(scroll: TabStripScroll, drag: DraggableState): Modifier = this
  .semantics {
    horizontalScrollAxisRange =
      ScrollAxisRange(
        value = { scroll.shown.scrolled.toFloat() },
        maxValue = { scroll.shown.layout.maxScroll.toFloat() },
      )
    scrollBy { x, _ ->
      scroll.scrollByHand(x)
      true
    }
  }
  .scrollableArea(scroll.scrollable, Orientation.Horizontal)
  .pointerInput(scroll) {
    awaitPointerEventScope {
      while (true) {
        val event = awaitPointerEvent()
        if (event.type != PointerEventType.Scroll) continue
        val change = event.changes.firstOrNull() ?: continue
        val delta = change.scrollDelta
        if (abs(delta.y) <= abs(delta.x)) continue
        scroll.scrollByHand(delta.y * WheelStep.toPx())
        change.consume()
      }
    }
  }
  .draggable(drag, Orientation.Horizontal)

private val FocusDirection.isTabKey: Boolean get() = this == FocusDirection.Next || this == FocusDirection.Previous

@Composable
private fun PlacedTabs(
  strip: ScrolledStrip,
  composed: List<Int>,
  modifier: Modifier,
  tab: @Composable (Int) -> Unit,
) {
  val tabs = strip.layout
  Layout(
    content = { composed.forEach { index -> key(tabs.idAt(index)) { tab(index) } } },
    modifier = modifier,
  ) { measurables, constraints ->
    val placeables = measurables.map { it.measure(Constraints.fixedWidth(tabs.tabWidth)) }
    layout(constraints.constrainWidth(tabs.width), placeables.maxOfOrNull { it.height } ?: 0) {
      placeables.forEachIndexed { at, placeable -> placeable.place(tabs.starts[composed[at]] - strip.scrolled, 0) }
    }
  }
}

@Composable
private fun StripMenu(viewed: @Composable () -> Int, onClearViewed: () -> Unit, onShortcuts: (() -> Unit)?) {
  var open by remember { mutableStateOf(false) }
  val groups = if (onShortcuts != null) 2 else 1
  Box {
    ButtonHint(MORE_LABEL) {
      IconButton(onClick = { open = true }) { Icon(more_vert, contentDescription = MORE_LABEL) }
    }
    GroupedMenu(expanded = open, onDismissRequest = { open = false }) {
      MenuGroup(0, groups) {
        val count = viewed()
        MenuAction(
          text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
              Text(
                "Clear viewed · $count",
                modifier = Modifier.semantics { contentDescription = clearViewedLabel(count) },
              )
              KbdBadge(Shortcuts.ClearViewed.label)
            }
          },
          enabled = count > 0,
          onClick = {
            open = false
            onClearViewed()
          },
        )
      }
      if (onShortcuts != null) {
        MenuGroup(1, groups) {
          MenuAction(
            text = {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(SHORTCUTS_ITEM, Modifier.weight(1f, fill = false))
                KbdBadge(Shortcuts.Help.label)
              }
            },
            onClick = {
              open = false
              onShortcuts()
            },
          )
        }
      }
    }
  }
}

internal const val SHORTCUTS_ITEM = "Keyboard shortcuts"

@Composable
internal fun rememberTwinSuffixes(tabs: List<TabState>): State<List<String>> =
  remember(tabs) { derivedStateOf { twinSuffixes(tabs.map { it.title }) } }

internal fun twinSuffixes(titles: List<String>): List<String> {
  var run = 0
  return titles.mapIndexed { index, title ->
    run = if (index > 0 && titles[index - 1] == title) run + 1 else 1
    if (run == 1) "" else " · $run"
  }
}

@Composable
internal fun TwinTitle(title: String, twin: String, untitled: Boolean, maxLines: Int, modifier: Modifier = Modifier) {
  val color = if (untitled) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified
  val style = MaterialTheme.typography.labelLarge
  Row(modifier, verticalAlignment = Alignment.Bottom) {
    Text(
      title,
      color = color,
      style = style,
      maxLines = maxLines,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.weight(1f, fill = false).testTag(TAB_TITLE_TAG),
    )
    if (twin.isNotEmpty()) {
      Text(twin, color = color, style = style, maxLines = 1, modifier = Modifier.testTag(TAB_TWIN_TAG))
    }
  }
}

internal const val HIDDEN_BEFORE_TAG = "tabs-hidden-before"
internal const val HIDDEN_AFTER_TAG = "tabs-hidden-after"
internal const val TAB_TITLE_TAG = "tab-title"
internal const val TAB_TWIN_TAG = "tab-twin"
internal const val TABS_VIEWPORT_TAG = "tabs-viewport"

private val CountSlotPadding = 4.dp

private val CountPadding = 8.dp

private fun countText(count: Int): String = "+$count"

private val countStyle: TextStyle @Composable get() = MaterialTheme.typography.labelMedium

@Composable
private fun countSlotWidth(widest: Int): Int {
  val text = rememberTextMeasurer().measure(countText(widest), countStyle, maxLines = 1)
  return with(LocalDensity.current) { text.size.width + 2 * (CountPadding.roundToPx() + CountSlotPadding.roundToPx()) }
}

@Composable
private fun HiddenCountSlot(count: Int, before: Boolean, width: Int, onShowAll: (() -> Unit)?) {
  Box(
    Modifier
      .width(with(LocalDensity.current) { width.toDp() })
      .testTag(if (before) HIDDEN_BEFORE_TAG else HIDDEN_AFTER_TAG)
      .padding(horizontal = CountSlotPadding),
    contentAlignment = if (before) Alignment.CenterStart else Alignment.CenterEnd,
  ) {
    if (count > 0) {
      val name = hiddenCountLabel(count, before)
      ButtonHint(SHOW_ALL_TABS_HINT.takeIf { onShowAll != null }) {
        HiddenCount(
          count,
          if (onShowAll == null) {
            Modifier
          } else {
            Modifier
              .clip(CircleShape)
              .clickable(role = Role.Button, onClickLabel = SHOW_ALL_TABS, onClick = onShowAll)
              .clearAndSetSemantics { contentDescription = name }
          },
        )
      }
    }
  }
}

internal fun hiddenCountLabel(count: Int, before: Boolean): String =
  "$count more ${if (count == 1) "tab" else "tabs"} ${if (before) "before" else "after"}"

internal const val SHOW_ALL_TABS = "Show all tabs"

internal val SHOW_ALL_TABS_HINT = "Show all tabs (${Shortcuts.TabSwitcher.label})"

internal val NEW_TAB_LABEL = "New tab (${Shortcuts.NewTab.label})"

internal const val MORE_LABEL = "More"

@Composable
private fun HiddenCount(count: Int, modifier: Modifier = Modifier) {
  Surface(
    shape = CircleShape,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    shadowElevation = 2.dp,
    modifier = modifier,
  ) {
    Text(
      countText(count),
      style = countStyle,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      maxLines = 1,
      softWrap = false,
      modifier = Modifier.padding(horizontal = CountPadding, vertical = 2.dp),
    )
  }
}

private class Pulse(val tabs: Set<TabId>)

private const val PULSE_SCALE = 1.08f

private val FocusRingWidth = 2.dp

internal const val CLOSE_TAB = "Close tab"

private val UnderlineWidth = 3.dp

private val UnderlineOffset = 2.dp


@Composable
private fun blockTones(): List<Color> = MaterialTheme.colorScheme.run { listOf(primary, tertiary, secondary, outline) }

@Composable
private fun Tab(
  tab: TabState,
  twin: String,
  selected: Boolean,
  favourited: Boolean,
  controller: TabsController,
  swell: () -> Float,
  onFocused: () -> Unit,
  seen: Boolean,
  underline: Color?,
  joinsNext: Boolean,
  modifier: Modifier,
) {
  var focused by remember { mutableStateOf(false) }
  val closable = controller.canClose(tab)
  val name = tab.title + twin
  val isActive = selected
  val interaction = remember { MutableInteractionSource() }
  val hovered by interaction.collectIsHoveredAsState()
  var previewing by remember { mutableStateOf(false) }
  LaunchedEffect(hovered) {
    if (hovered) delay(PREVIEW_DELAY)
    previewing = hovered
  }
  Surface(
    shape = TabShape,
    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
    modifier = modifier
      .then(if (underline == null) Modifier else Modifier.blockUnderline(underline, joinsNext))
      .alpha(if (seen) SEEN_ALPHA else 1f)
      .semantics(mergeDescendants = true) {
        contentDescription = name
        role = Role.Tab
        this.selected = isActive
        tabStates(seen, favourited)?.let { stateDescription = it }
        if (closable) customActions = listOf(CustomAccessibilityAction(CLOSE_TAB) { controller.close(tab.id); true })
      }
      .graphicsLayer {
        scaleX = swell()
        scaleY = swell()
      }
      .height(36.dp)
      .hoverable(interaction)
      .border(
        width = if (focused) FocusRingWidth else 0.dp,
        color = if (focused) MaterialTheme.colorScheme.primary else Color.Transparent,
        shape = TabShape,
      )
      .clip(TabShape)
      .onFocusChanged {
        focused = it.isFocused
        if (it.isFocused) onFocused()
      }
      .openOnClick(onOpen = { controller.jumpTo(tab.id) }, onOpenInNewTab = { controller.close(tab.id) }),
  ) {
    if (previewing) TabPreview(tab, twin)
    Row(Modifier.padding(start = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
      Box {
        TabIcon(tab.top, decorative = true)
        if (favourited) FavouritedMark(Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 4.dp), spoken = false)
      }
      Spacer(Modifier.width(8.dp))
      TwinTitle(tab.title, twin, tab.untitled, maxLines = 1, Modifier.weight(1f))
      Spacer(Modifier.width(8.dp))
      Box(Modifier.size(16.dp)) {
        if (closable) CloseCross(onClose = { controller.close(tab.id) })
      }
    }
  }
}

private fun Modifier.blockUnderline(color: Color, joinsNext: Boolean): Modifier = drawBehind {
  val y = size.height + UnderlineOffset.toPx()
  val end = size.width + if (joinsNext) TabGap.toPx() else 0f
  drawLine(color, Offset(0f, y), Offset(end, y), strokeWidth = UnderlineWidth.toPx())
}

@Composable
private fun CloseCross(onClose: () -> Unit) {
  Box(
    Modifier
      .fillMaxSize()
      .clip(CircleShape)
      .focusProperties { canFocus = false }
      .openOnClick(onClose, onClose),
    contentAlignment = Alignment.Center,
  ) {
    Icon(close, contentDescription = CLOSE_TAB, modifier = Modifier.size(14.dp))
  }
}

@Composable
internal fun FavouritedMark(modifier: Modifier, spoken: Boolean = true) {
  Surface(
    shape = CircleShape,
    color = MaterialTheme.colorScheme.primary,
    contentColor = MaterialTheme.colorScheme.onPrimary,
    modifier = modifier,
  ) {
    Icon(
      favorite_filled,
      contentDescription = FAVOURITED_TAB.takeIf { spoken },
      modifier = Modifier.padding(2.dp).size(8.dp).testTag(FAVOURITED_MARK_TAG),
    )
  }
}

internal const val FAVOURITED_MARK_TAG = "favourited-mark"

internal fun tabStates(seen: Boolean, favourited: Boolean): String? =
  listOfNotNull("Seen".takeIf { seen }, FAVOURITED_TAB.takeIf { favourited }).joinToString(", ").ifEmpty { null }

internal const val FAVOURITED_TAB = "Favourited"

@Composable
internal fun TabIcon(route: Route?, size: Dp = 18.dp, decorative: Boolean = false, picture: Boolean = true) {
  val iconModifier = Modifier.size(size)
  val preview = if (picture) lonePicture(route) else null
  val thumbnail = preview?.let { rememberAsyncImagePainter(cachedPostImageRequest(LocalPlatformContext.current, it)) }
  val failed = thumbnail?.state?.collectAsState()?.value is AsyncImagePainter.State.Error
  when {
    thumbnail != null && !failed -> Image(
      thumbnail,
      contentDescription = null,
      contentScale = ContentScale.Crop,
      modifier = iconModifier.clip(RoundedCornerShape(4.dp)),
    )
    route is Route.Post -> Icon(image, contentDescription = "Post".takeUnless { decorative }, modifier = iconModifier)
    route?.isBooks == true || route is Route.Book ->
      Icon(menu_book, contentDescription = BOOKS_TITLE.takeUnless { decorative }, modifier = iconModifier)
    else -> Icon(grid_view, contentDescription = "Grid".takeUnless { decorative }, modifier = iconModifier)
  }
}

internal fun lonePicture(route: Route?): PostImage? = when (route) {
  is Route.Post -> route.md5?.let { PostImage(route.id, it, Variant.Preview, null) }
  is Route.Book -> route.cover?.let { PostImage(route.id, it, Variant.Preview, null) }
  else -> null
}

private val PREVIEW_DELAY = 600.milliseconds

private val PreviewWidth = 264.dp

@Composable
private fun TabPreview(tab: TabState, twin: String, imageLoader: ImageLoader = koinInject()) {
  val contents = remember(tab) { tab.topContents() }
  val bytes = remember(tab) {
    tab.allContents().takeIf { it.isNotEmpty() }
      ?.let { estimateTabBytes(it, imageLoader.memoryCache?.decodedBytes().orEmpty()) }
  }
  val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
  Popup(popupPositionProvider = remember(gap) { BelowAnchor(gap) }, properties = PopupProperties(focusable = false)) {
    Surface(
      shape = RoundedCornerShape(12.dp),
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
      shadowElevation = 6.dp,
      modifier = Modifier.width(PreviewWidth),
    ) {
      Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TwinTitle(tab.title, twin, tab.untitled, maxLines = 2, Modifier.padding(horizontal = 4.dp))
        val images = contents?.preview.orEmpty()
        when {
          images.isEmpty() -> Unit
          tab.top is Route.Post -> PreviewImage(images.first(), Modifier.fillMaxWidth().height(160.dp))
          else -> images.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
              row.forEach { PreviewImage(it, Modifier.weight(1f).aspectRatio(1f)) }
              repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
          }
        }
        if (bytes != null) {
          Text(
            "Memory usage ≈ ${formatBytes(bytes)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
          )
        }
      }
    }
  }
}

@Composable
internal fun PreviewImage(image: PostImage, modifier: Modifier) {
  Box(modifier.clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
    AsyncImage(
      model = cachedPostImageRequest(LocalPlatformContext.current, image),
      contentDescription = null,
      contentScale = ContentScale.Crop,
      modifier = Modifier.matchParentSize(),
    )
  }
}

private class BelowAnchor(private val gap: Int) : PopupPositionProvider {
  override fun calculatePosition(
    anchorBounds: IntRect,
    windowSize: IntSize,
    layoutDirection: LayoutDirection,
    popupContentSize: IntSize,
  ) = IntOffset(
    anchorBounds.left.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width)),
    anchorBounds.bottom + gap,
  )
}
