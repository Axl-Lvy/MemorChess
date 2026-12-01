package proj.memorchess.axl.test_util

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import proj.memorchess.axl.core.streak.StreakMilestone
import proj.memorchess.axl.core.streak.StreakTracker

/** Collects every milestone [tracker] emits from now on into the returned list. */
internal fun TestScope.collectMilestones(tracker: StreakTracker): List<StreakMilestone> {
  val received = mutableListOf<StreakMilestone>()
  backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
    tracker.milestones.toList(received)
  }
  return received
}
