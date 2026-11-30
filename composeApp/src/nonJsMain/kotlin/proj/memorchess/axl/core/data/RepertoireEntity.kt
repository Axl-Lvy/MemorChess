package proj.memorchess.axl.core.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlin.time.Instant
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq

/** Room entity representing a [DataRepertoire]. */
@Entity(
  tableName = "RepertoireEntity",
  indices = [Index(value = ["isDeleted"]), Index(value = ["updatedAt"])],
)
data class RepertoireEntity(
  @PrimaryKey(autoGenerate = false) val repertoireId: String,
  val name: String,
  val color: String?,
  val installedVersion: Int? = null,
  val isDeleted: Boolean = false,
  val updatedAt: Instant = DateUtil.now(),
  val originDevice: String = "",
  val deviceSeq: Long = 0L,
) {

  fun toDataRepertoire(): DataRepertoire =
    DataRepertoire(
      id = repertoireId,
      name = name,
      color = color?.let(RepertoireColor::fromNameOrNull),
      installedVersion = installedVersion,
      isDeleted = isDeleted,
      updatedAt = updatedAt,
      originDevice = DeviceId(originDevice),
      deviceSeq = DeviceSeq(deviceSeq),
    )

  companion object {
    fun convertToEntity(repertoire: DataRepertoire): RepertoireEntity =
      RepertoireEntity(
        repertoireId = repertoire.id,
        name = repertoire.name,
        color = repertoire.color?.name,
        installedVersion = repertoire.installedVersion,
        isDeleted = repertoire.isDeleted,
        updatedAt = repertoire.updatedAt,
        originDevice = repertoire.originDevice.value,
        deviceSeq = repertoire.deviceSeq.value,
      )
  }
}
