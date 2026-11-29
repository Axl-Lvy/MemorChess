package proj.memorchess.axl.ui.components.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.datetime.isoDayNumber
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.brand_wordmark_first
import memorchess.composeapp.generated.resources.brand_wordmark_second
import memorchess.composeapp.generated.resources.side_rail_day_streak
import memorchess.composeapp.generated.resources.side_rail_today_done
import memorchess.composeapp.generated.resources.side_rail_today_progress
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.graph.TrainingScheduler
import proj.memorchess.axl.core.streak.StreakTracker
import proj.memorchess.axl.ui.components.brand.BrandMark
import proj.memorchess.axl.ui.components.today.WeekStrip
import proj.memorchess.axl.ui.theme.LocalKineticPalette
import proj.memorchess.axl.ui.theme.LocalKineticTypography

/** Rail width. */
private val SIDE_BAR_WIDTH = 232.dp

/** Thickness of the rail's right line. */
private val RAIL_BORDER = 1.5.dp

/** Vertical inset of the rail's content. */
private val RAIL_VERTICAL_PADDING = 20.dp

/** Horizontal inset of the rail's content. */
private val RAIL_HORIZONTAL_PADDING = 14.dp

/** Gap between the rail's stacked blocks and between nav rows. */
private val RAIL_GAP = 8.dp

/** Brand tile size at the top of the rail. */
private val BRAND_TILE = 34.dp

/** Corner radius of a nav row, matching the bottom bar's active pill. */
private val ROW_SHAPE = RoundedCornerShape(14.dp)

/** Vertical padding inside a nav row. */
private val ROW_VERTICAL_PADDING = 11.dp

/** Horizontal padding inside a nav row. */
private val ROW_HORIZONTAL_PADDING = 12.dp

/** Gap between a row's icon, label and badge. */
private val ROW_GAP = 11.dp

/** Icon size inside a rail row. */
private val RAIL_ICON_SIZE = 21.dp

/** Corner radius of the row's count badge. */
private val BADGE_SHAPE = RoundedCornerShape(8.dp)

/** Offset of the streak card's hard bottom edge. */
private val STREAK_EDGE_OFFSET = 3.dp

/** Fixed gap between the streak card and the first nav row. */
private val STREAK_NAV_SPACER = 6.dp

/** Snapshot of the numbers shown on the rail; `null` until the first fetch resolves. */
@Immutable
private data class RailStats(val streak: Int, val done: Int, val target: Int, val due: Int)

/**
 * Compact-height chrome rail: a brand row, a streak card and the [KineticSideNav] rows, in a
 * scrolling column.
 *
 * The streak target is `cardsCompletedToday() + dueCount()`. [TrainingScheduler.pendingCount] is
 * not used, since it counts a card graded today twice. The Training badge still uses
 * `pendingCount()`. A zero target drops the `/target` part instead of inventing a number.
 *
 * The rail refreshes on navigation ([currentRoute] is a `produceState` key), not live.
 *
 * @param items Route entries to render as nav rows.
 * @param currentRoute Active route label (matched against `item.destination.getLabel()`).
 * @param onSelect Invoked with the tapped item.
 * @param modifier Outer modifier.
 * @param itemModifier Optional per-row modifier, e.g. for attaching `Modifier.testTag(...)`.
 * @param streakTracker Source of the streak and today's completed count.
 * @param scheduler Source of the still-due count driving the target and the Training badge.
 */
@Composable
fun KineticSideBar(
  items: List<NavigationBarItemContent>,
  currentRoute: String,
  onSelect: (NavigationBarItemContent) -> Unit,
  modifier: Modifier = Modifier,
  itemModifier: (NavigationBarItemContent) -> Modifier = { Modifier },
  streakTracker: StreakTracker = koinInject(),
  scheduler: TrainingScheduler = koinInject(),
) {
  val palette = LocalKineticPalette.current
  val stats by
    produceState<RailStats?>(null, streakTracker, scheduler, currentRoute) {
      val done = streakTracker.cardsCompletedToday()
      val due = scheduler.pendingCount()
      val target = done + scheduler.dueCount()
      value =
        RailStats(streak = streakTracker.streakDays(), done = done, target = target, due = due)
    }
  Column(
    modifier =
      modifier
        .width(SIDE_BAR_WIDTH)
        .fillMaxHeight()
        .background(palette.panel)
        .drawWithContent {
          drawContent()
          val borderPx = RAIL_BORDER.toPx()
          drawRect(
            color = palette.line,
            topLeft = Offset(size.width - borderPx, 0f),
            size = Size(borderPx, size.height),
          )
        }
        .windowInsetsPadding(WindowInsets.systemBars)
        .verticalScroll(rememberScrollState())
        .padding(vertical = RAIL_VERTICAL_PADDING, horizontal = RAIL_HORIZONTAL_PADDING),
    verticalArrangement = Arrangement.spacedBy(RAIL_GAP),
  ) {
    RailBrandRow()
    StreakCard(streak = stats?.streak, done = stats?.done ?: 0, target = stats?.target ?: 0)
    Spacer(modifier = Modifier.height(STREAK_NAV_SPACER))
    KineticSideNav(
      items = items,
      currentRoute = currentRoute,
      onSelect = onSelect,
      itemModifier = itemModifier,
      badgeCount = { item -> if (item == NavigationBarItemContent.Training) stats?.due else null },
    )
  }
}

/**
 * Brand tile plus wordmark at the top of the rail.
 *
 * The wordmark uses the top bar's "MEMOR/CHESS" split.
 */
@Composable
private fun RailBrandRow() {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  val first = stringResource(Res.string.brand_wordmark_first)
  val second = stringResource(Res.string.brand_wordmark_second)
  val wordmark: AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(color = palette.ink)) { append(first) }
    withStyle(SpanStyle(color = palette.action, fontWeight = FontWeight.ExtraBold)) { append("/") }
    withStyle(SpanStyle(color = palette.ink)) { append(second) }
  }
  Row(
    modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    BrandMark(size = BRAND_TILE)
    Text(
      text = wordmark,
      style = typography.brand.copy(fontSize = 18.sp, fontWeight = FontWeight.ExtraBold),
      // Clip rather than ellipsize, so a large font scale cannot wrap the wordmark and push the
      // streak card down.
      maxLines = 1,
      overflow = TextOverflow.Clip,
    )
  }
}

/**
 * Streak card: the day count beside a "DAY STREAK" label over today's progress.
 *
 * Shared between [KineticSideBar] and [KineticDesktopRail]. Renders with both number slots empty
 * while [streak] is still `null`, so the card never flashes a "0" it is about to replace. The whole
 * card inks with `onStreak` in both themes.
 *
 * @param streak Resolved streak count, or `null` while the first fetch is in flight.
 * @param done Cards completed today; ignored while [streak] is `null`.
 * @param target Today's goal target; ignored while [streak] is `null`.
 */
@Composable
internal fun StreakCard(streak: Int?, done: Int, target: Int) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  val shape = MaterialTheme.shapes.small
  val todayLine =
    when {
      streak == null -> ""
      target > 0 -> stringResource(Res.string.side_rail_today_progress, done, target)
      else -> stringResource(Res.string.side_rail_today_done, done)
    }
  Row(
    modifier =
      Modifier.fillMaxWidth()
        .drawBehind {
          translate(top = STREAK_EDGE_OFFSET.toPx()) {
            drawOutline(
              outline = shape.createOutline(size, layoutDirection, this),
              color = palette.streakEdge,
            )
          }
        }
        .background(palette.streak, shape)
        .clip(shape)
        .padding(vertical = 12.dp, horizontal = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text(
      text = streak?.toString() ?: "",
      style = typography.displayLg.copy(fontSize = 26.sp, color = palette.onStreak),
    )
    Column {
      Text(
        // 0 while stats are still loading: the plural form a real streak of 0 would use.
        text = pluralStringResource(Res.plurals.side_rail_day_streak, streak ?: 0),
        style = typography.labelSm.copy(fontWeight = FontWeight.Black, color = palette.onStreak),
      )
      Text(
        text = todayLine,
        style =
          typography.bodySm.copy(
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = palette.onStreak,
          ),
      )
    }
  }
}

/**
 * Kinetic wide-screen side navigation: full-width labelled rows.
 *
 * Each row is an icon, an uppercase label and an optional count badge. The active row fills with
 * `actionDim` at a 14.dp radius and inks with `action`; inactive rows paint nothing (their style
 * colour is `actionDim` at alpha 0) and ink with `ink3`. Unlike the bottom bar's pill the fill is
 * **not** animated — a full-row fill is not an appearing pill, and keeping it static leaves the
 * rail with no animation cost and no reduce-motion settings read. The row icons skip the bottom
 * bar's selection pop for the same reason.
 *
 * @param items Navigation entries; rendered in the order supplied.
 * @param currentRoute The current route label; compared against [NavigationBarItemContent]'s
 *   destination label to determine the active row.
 * @param onSelect Invoked when the user taps a row.
 * @param modifier Optional layout modifier.
 * @param itemModifier Optional per-row modifier, e.g. for attaching `Modifier.testTag(...)`.
 * @param badgeCount Optional trailing count per item; `null` or a non-positive value renders no
 *   badge.
 */
@Composable
fun KineticSideNav(
  items: List<NavigationBarItemContent>,
  currentRoute: String,
  onSelect: (NavigationBarItemContent) -> Unit,
  modifier: Modifier = Modifier,
  itemModifier: (NavigationBarItemContent) -> Modifier = { Modifier },
  badgeCount: (NavigationBarItemContent) -> Int? = { null },
) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(RAIL_GAP)) {
    items.forEach { item ->
      val active = isActive(item, currentRoute)
      val style = kineticNavCellStyle(palette, active)
      Row(
        modifier =
          Modifier.fillMaxWidth()
            // Clip first so the ripple respects the row's corners.
            .clip(ROW_SHAPE)
            .then(itemModifier(item))
            .semantics { selected = active }
            // No-op on the current screen; the node stays clickable for its test tag.
            .clickable(enabled = true, onClick = { if (!active) onSelect(item) })
            .background(style.pill, ROW_SHAPE)
            .padding(vertical = ROW_VERTICAL_PADDING, horizontal = ROW_HORIZONTAL_PADDING),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ROW_GAP),
      ) {
        // Rail icons never pop.
        NavCellIcon(item, style.content, size = RAIL_ICON_SIZE, active = false)
        Text(
          // Uppercase, as in the bottom bar.
          text = stringResource(item.destination.displayNameRes()).uppercase(),
          style =
            typography.label.copy(
              fontSize = 13.5.sp,
              fontWeight = style.labelWeight,
              letterSpacing = 0.em,
              color = style.content,
            ),
          modifier = Modifier.weight(1f),
        )
        badgeCount(item)
          ?.takeIf { it > 0 }
          ?.let { count ->
            Box(
              modifier =
                Modifier.background(palette.action, BADGE_SHAPE)
                  .padding(vertical = 2.dp, horizontal = 7.dp),
            ) {
              Text(
                text = count.toString(),
                style =
                  typography.labelSm.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.em,
                    color = palette.onAction,
                  ),
              )
            }
          }
      }
    }
  }
}

/** Snapshot of the numbers [KineticDesktopRail] renders; `null` until the first fetch resolves. */
@Immutable
private data class DesktopRailStats(
  val streak: Int,
  val done: Int,
  val target: Int,
  val due: Int,
  val week: List<Boolean>,
  val todayIsoIndex: Int,
)

/**
 * Desktop rail for wide, tall windows. The brand, streak and nav rows scroll in the middle, and a
 * [WeekStrip] stays pinned to the bottom edge.
 *
 * The streak target follows the same rule as [KineticSideBar]. The week strip uses
 * [StreakTracker.weekActivity].
 *
 * @param items Route entries to render as nav rows.
 * @param currentRoute Active route label (matched against `item.destination.getLabel()`).
 * @param onSelect Invoked with the tapped item.
 * @param modifier Outer modifier.
 * @param itemModifier Optional per-row modifier, e.g. for attaching `Modifier.testTag(...)`.
 * @param streakTracker Source of the streak, today's completed count and this week's activity.
 * @param scheduler Source of the still-due count driving the target and the Training badge.
 */
@Composable
fun KineticDesktopRail(
  items: List<NavigationBarItemContent>,
  currentRoute: String,
  onSelect: (NavigationBarItemContent) -> Unit,
  modifier: Modifier = Modifier,
  itemModifier: (NavigationBarItemContent) -> Modifier = { Modifier },
  streakTracker: StreakTracker = koinInject(),
  scheduler: TrainingScheduler = koinInject(),
) {
  val palette = LocalKineticPalette.current
  val stats by
    produceState<DesktopRailStats?>(null, streakTracker, scheduler, currentRoute) {
      val done = streakTracker.cardsCompletedToday()
      val due = scheduler.pendingCount()
      val target = done + scheduler.dueCount()
      value =
        DesktopRailStats(
          streak = streakTracker.streakDays(),
          done = done,
          target = target,
          due = due,
          week = streakTracker.weekActivity(),
          todayIsoIndex = DateUtil.today().dayOfWeek.isoDayNumber,
        )
    }
  Column(
    modifier =
      modifier
        .width(SIDE_BAR_WIDTH)
        .fillMaxHeight()
        .background(palette.panel)
        .drawWithContent {
          drawContent()
          val borderPx = RAIL_BORDER.toPx()
          drawRect(
            color = palette.line,
            topLeft = Offset(size.width - borderPx, 0f),
            size = Size(borderPx, size.height),
          )
        }
        .windowInsetsPadding(WindowInsets.systemBars)
        .padding(vertical = RAIL_VERTICAL_PADDING, horizontal = RAIL_HORIZONTAL_PADDING),
  ) {
    Column(
      modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
      verticalArrangement = Arrangement.spacedBy(RAIL_GAP),
    ) {
      RailBrandRow()
      StreakCard(streak = stats?.streak, done = stats?.done ?: 0, target = stats?.target ?: 0)
      Spacer(modifier = Modifier.height(STREAK_NAV_SPACER))
      KineticSideNav(
        items = items,
        currentRoute = currentRoute,
        onSelect = onSelect,
        itemModifier = itemModifier,
        badgeCount = { item ->
          if (item == NavigationBarItemContent.Training) stats?.due else null
        },
      )
    }
    stats?.let {
      Spacer(modifier = Modifier.height(RAIL_GAP))
      WeekStrip(
        week = it.week,
        todayIsoIndex = it.todayIsoIndex,
        tagPrefix = "rail_week",
        // Today's default cell size does not fit seven across in the rail; the rail icon size does.
        cellSize = RAIL_ICON_SIZE,
      )
    }
  }
}
