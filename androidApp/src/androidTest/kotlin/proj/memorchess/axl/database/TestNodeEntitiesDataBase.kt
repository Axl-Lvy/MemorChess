package proj.memorchess.axl.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import proj.memorchess.axl.core.data.CustomDatabase
import proj.memorchess.axl.core.data.DataNode
import proj.memorchess.axl.core.data.MoveEntity
import proj.memorchess.axl.core.data.NodeEntityDao
import proj.memorchess.axl.core.data.NodeWithMoves
import proj.memorchess.axl.core.data.PositionKeyCodec
import proj.memorchess.axl.core.date.DateUtil
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.core.graph.PreviousAndNextMoves
import proj.memorchess.axl.core.scheduling.CardStateFactory
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceIdentity
import proj.memorchess.axl.core.sync.DeviceSeq

class TestNodeEntitiesDataBase {
  private lateinit var nodeEntityDao: NodeEntityDao
  private lateinit var db: CustomDatabase

  @Before
  fun createDb() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    db = Room.inMemoryDatabaseBuilder(context, CustomDatabase::class.java).build()
    nodeEntityDao = db.getNodeEntityDao()
  }

  @After
  @Throws(IOException::class)
  fun closeDb() {
    db.close()
  }

  @Test
  fun writeAndReadNode() {
    val retrievedNodes: List<NodeWithMoves>
    val game = GameEngine()
    runBlocking {
      nodeEntityDao.insertNodeAndMoves(
        listOf(
          NodeWithMoves.convertToEntity(
            DataNode(
              game.toPositionKey(),
              PreviousAndNextMoves(),
              CardStateFactory.new(),
              originDevice = TEST_DEVICE,
              deviceSeq = DeviceSeq(1L),
            ),
          ),
        ),
      )
      retrievedNodes = nodeEntityDao.getNodesPage(PAGE_LIMIT)
    }
    assertEquals(1, retrievedNodes.size)
    assertNotNull(retrievedNodes.first())
    assertTrue { retrievedNodes.first().nextMoves.isEmpty() }
    assertEquals(game.toPositionKey(), retrievedNodes.first().toStoredNode().positionKey)
  }

  @Test
  fun testDeleteAll() {
    val retrievedNode: NodeWithMoves?
    val game = GameEngine()
    runBlocking {
      nodeEntityDao.insertNodeAndMoves(
        listOf(
          NodeWithMoves.convertToEntity(
            DataNode(
              game.toPositionKey(),
              PreviousAndNextMoves(),
              CardStateFactory.new(),
              originDevice = TEST_DEVICE,
              deviceSeq = DeviceSeq(1L),
            ),
          ),
        ),
      )
      nodeEntityDao.eraseAllNodes()
      retrievedNode = nodeEntityDao.getNodesPage(PAGE_LIMIT).firstOrNull()
    }
    assertNull(retrievedNode)
  }

  @Test
  fun testDeleteSingle() {
    val retrievedNodes: List<NodeWithMoves>
    val game = GameEngine()
    val rootPositionKey = game.toPositionKey()
    game.playSanMove("e4")
    val linkMove =
      MoveEntity(
        PositionKeyCodec.encode(rootPositionKey),
        PositionKeyCodec.encode(game.toPositionKey()),
        "e4",
        true,
      )
    val now = DateUtil.now()
    val rootNode =
      DataNode(
        rootPositionKey,
        PreviousAndNextMoves(listOf(), listOf(linkMove.toStoredMove())),
        CardStateFactory.new(),
        0,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )
    val childNode =
      DataNode(
        game.toPositionKey(),
        PreviousAndNextMoves(),
        CardStateFactory.new(),
        0,
        originDevice = TEST_DEVICE,
        deviceSeq = DeviceSeq(1L),
      )
    val identity = DeviceIdentity.ephemeral()
    runBlocking {
      nodeEntityDao.insertNodeAndMoves(listOf(NodeWithMoves.convertToEntity(rootNode)))
      nodeEntityDao.insertNodeAndMoves(listOf(NodeWithMoves.convertToEntity(childNode)))
      nodeEntityDao.softDeleteNode(
        PositionKeyCodec.encode(childNode.positionKey),
        now,
        identity.originDevice.value,
        identity.nextDeviceSeq().value,
      )
      retrievedNodes = nodeEntityDao.getNodesPage(PAGE_LIMIT)
    }
    assertEquals(1, retrievedNodes.size)
    assertContains(
      retrievedNodes.first().nextMoves.map { it.toStoredMove() },
      linkMove.toStoredMove(),
    )
    assertEquals(rootPositionKey, retrievedNodes.first().toStoredNode().positionKey)
  }

  private companion object {
    /** Bounded page size large enough to read back every node these tiny fixtures insert. */
    const val PAGE_LIMIT = 100
  }
}

private val TEST_DEVICE = DeviceId("test-device")
