package proj.memorchess.axl.core.data

import kotlinx.datetime.LocalDate

/** Local only storage of [DailyActivityRecord]s, one per calendar day. Not synced. */
interface DailyActivityStore {

  /** Reads [date]'s record, or `null` when no review has ever been recorded for it. */
  suspend fun getRecord(date: LocalDate): DailyActivityRecord?

  /** Stores [record], replacing any record for the same date. */
  suspend fun putRecord(record: DailyActivityRecord)

  /** Hard wipes every recorded date. */
  suspend fun eraseAll()
}

expect fun getPlatformSpecificDailyActivityStore(): DailyActivityStore
