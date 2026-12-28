package org.webctc

import dev.architectury.event.EventResult
import dev.architectury.event.events.common.BlockEvent
import dev.architectury.event.events.common.InteractionEvent
import dev.architectury.event.events.common.TickEvent
import io.ktor.server.websocket.*
import jp.ngt.rtm.RTMBlock
import jp.ngt.rtm.rail.TileEntityLargeRailBase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import net.minecraft.ChatFormatting.RED
import net.minecraft.ChatFormatting.WHITE
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Items
import org.webctc.cache.RuntimeSnapshotData
import org.webctc.common.types.PosInt
import org.webctc.common.types.railgroup.RailGroup
import org.webctc.railgroup.RailGroupData
import org.webctc.railgroup.RailGroupStateWS
import org.webctc.railgroup.tick
import org.webctc.railgroup.update
import org.webctc.router.api.Connection
import org.webctc.router.api.RailGroupRouter
import org.webctc.signal.SignalStateWS
import org.webctc.tecon.TeConRuntimeManager
import org.webctc.utils.flushPendingBlockWrites
import java.util.*
import kotlin.uuid.Uuid
import kotlin.uuid.toKotlinUuid

/** 1.7.10 Forge / FML event subscribers, on Architectury events */
class WebCTCEventHandler {
    fun register() {
        InteractionEvent.RIGHT_CLICK_BLOCK.register { player, hand, pos, _ ->
            onPlayerInteract(player, hand, pos)
            EventResult.pass()
        }
        BlockEvent.BREAK.register { level, pos, _, player, _ ->
            if (onBreakBlock(level, pos, player)) EventResult.interruptFalse() else EventResult.pass()
        }
        TickEvent.SERVER_POST.register(::onServerTick)
    }

    /** PlayerInteractEvent RIGHT_CLICK_BLOCK (server side): the pos setter items send the clicked block to the web client */
    private fun onPlayerInteract(player: Player, hand: InteractionHand, pos: BlockPos) {
        // 1.7.10 PlayerInteractEvent fired once per click with the held item; 1.20 fires per hand
        if (hand != InteractionHand.MAIN_HAND) return
        val itemStack = player.mainHandItem
        val world = player.level()
        if (world is ServerLevel && itemStack.isEnchanted) {
            val item = itemStack.item
            val uuid = player.uuid.toKotlinUuid()
            val blockPos = PosInt(pos.x, pos.y, pos.z)
            if (item == Items.STICK && itemStack.hoverName.string == "BlockPosSetter") {
                RailGroupRouter.blockPosConnection[uuid]?.trySendBlockPos(player, blockPos)
            } else if (item == Items.BLAZE_ROD && itemStack.hoverName.string == "SignalPosSetter" && world.getBlockState(pos).block == RTMBlock.signal) {
                RailGroupRouter.signalPosConnection[uuid]?.trySendBlockPos(player, blockPos)
            }
        }
    }

    /** BlockEvent.BreakEvent: rails used by a RailGroup cannot be broken; true = cancel */
    private fun onBreakBlock(level: net.minecraft.world.level.Level, pos: BlockPos, player: Player?): Boolean {
        val tile = level.getBlockEntity(pos)
        if (tile is TileEntityLargeRailBase) {
            val core = tile.railCore ?: return false
            val corePos = PosInt(core.x, core.y, core.z)
            val usedByWebCTC = RailGroupData.railGroupList.map { it.railPosList }.flatten().any { it == corePos }
            if (usedByWebCTC) {
                player?.sendSystemMessage(Component.literal("${RED}This rail is managed by WebCTC(RailGroup)."))

                val uuids = RailGroupData.railGroupList
                    .filter { it.railPosList.contains(corePos) }
                    .map(RailGroup::uuid)
                    .joinToString(transform = Uuid::toString)

                player?.sendSystemMessage(
                    Component.literal("${RED}If you want to break this rail, first remove it from $uuids.")
                )
                return true
            }
        }
        return false
    }


    private var tickCount = 0
    private var runtimeSnapshotTickCount = 1

    /** TickEvent.ServerTickEvent, phase END */
    private fun onServerTick(server: MinecraftServer) {
        if (!WebCTCCore.INSTANCE.started) return
        // 1.7.10 counted both tick phases (START and END) and checked 20 in END: the caches refreshed every 10 ticks
        tickCount += 2
        ServerThreadTaskQueue.drain()
        flushPendingBlockWrites()
        if (++runtimeSnapshotTickCount >= 2) {
            RuntimeSnapshotData.update()
            runtimeSnapshotTickCount = 0
        }
        if (tickCount == 20) {
            WebCTCCore.INSTANCE.railData.update()
            WebCTCCore.INSTANCE.signalData.update()
            RailGroupData.railGroupList.forEach { it.update() }
            tickCount = 0
        }
        RailGroupData.railGroupList.forEach { it.tick() }
        RailGroupData.updateLocks()
        TeConRuntimeManager.tick()
        SignalStateWS.sendAll()
        RailGroupStateWS.sendAll()
    }
}

fun Connection.trySendBlockPos(player: Player, pos: PosInt) {
    player.sendSystemMessage(Component.literal("${WebCTCCore.IN_CHAT_LOGO} $WHITE$pos was sent to web client."))
    player.playSoundAtEntity(SoundEvents.ARROW_SHOOT, 0.5f, 0.4f / (Random().nextFloat() * 0.4f + 0.8f))
    MainScope().launch(Dispatchers.IO) {
        session.sendSerialized(pos)
    }
}

/** 1.7.10 World#playSoundAtEntity: heard by every player near the entity, the entity included */
fun Player.playSoundAtEntity(sound: SoundEvent, volume: Float, pitch: Float) {
    this.level().playSound(null, this.x, this.y, this.z, sound, SoundSource.PLAYERS, volume, pitch)
}
