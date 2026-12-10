package org.webctc.router.api

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.sessions.*
import io.ktor.server.websocket.*
import net.minecraft.ChatFormatting.GOLD
import net.minecraft.ChatFormatting.WHITE
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import org.webctc.WebCTCCore
import org.webctc.ServerThreadTaskQueue
import org.webctc.common.types.PosInt
import org.webctc.common.types.railgroup.RailGroup
import org.webctc.common.types.railgroup.RailGroupFolder
import org.webctc.openapi.OpenApiRoute
import org.webctc.railgroup.RailGroupData
import org.webctc.railgroup.RailGroupStateWS
import org.webctc.railgroup.create
import org.webctc.railgroup.delete
import org.webctc.playSoundAtEntity
import org.webctc.router.WebCTCRouter
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid
import java.util.concurrent.ConcurrentHashMap

class RailGroupRouter : WebCTCRouter() {
    companion object {
        val blockPosConnection = ConcurrentHashMap<Uuid, Connection?>()
        val signalPosConnection = ConcurrentHashMap<Uuid, Connection?>()
    }

    override fun install(application: Route): Route.() -> Unit = {
        @OpenApiRoute(summary = "List rail groups", response = RailGroup::class, responseList = true)
        get {
            call.respond(RailGroupData.railGroupList)
        }

        route("/folders") {
            @OpenApiRoute(
                docPath = "/folders",
                summary = "List rail group folders",
                response = RailGroupFolder::class,
                responseList = true
            )
            get {
                call.respond(RailGroupData.folderList)
            }
            authenticate("auth-session") {
                @OpenApiRoute(
                    docPath = "/folders",
                    summary = "Create a rail group folder",
                    response = RailGroupFolder::class,
                    authenticated = true
                )
                post {
                    val folder = RailGroupFolder.create()
                    call.respond(folder)
                    WebCTCCore.INSTANCE.railGroupData.markDirty()
                }
                route("/{Folder}") {
                    @OpenApiRoute(
                        docPath = "/folders/{Folder}",
                        summary = "Update a rail group folder",
                        request = RailGroupFolder::class,
                        response = RailGroupFolder::class,
                        authenticated = true
                    )
                    put {
                        val folder = call.getFolder() ?: return@put
                        val updated: RailGroupFolder = call.receive()
                        folder.updateBy(updated)
                        call.respond(folder)
                        WebCTCCore.INSTANCE.railGroupData.markDirty()
                    }
                    @OpenApiRoute(
                        docPath = "/folders/{Folder}",
                        summary = "Delete a rail group folder",
                        authenticated = true
                    )
                    delete {
                        val folder = call.getFolder() ?: return@delete
                        val parentUuid = folder.parentUuid
                        RailGroupData.folderList
                            .filter { it.parentUuid == folder.uuid }
                            .forEach { it.parentUuid = parentUuid }
                        RailGroupData.railGroupList
                            .filter { it.folderUuid == folder.uuid }
                            .forEach { it.folderUuid = parentUuid }
                        folder.delete()
                        call.respond(HttpStatusCode.OK)
                        WebCTCCore.INSTANCE.railGroupData.markDirty()
                    }
                }
            }
        }

        route("/{RailGroup}") {
            @OpenApiRoute(docPath = "/{RailGroup}", summary = "Get a rail group", response = RailGroup::class)
            get {
                call.getRailGroup()?.let { call.respond(it) }
            }
        }

        route("/state") {
            @OpenApiRoute(docPath = "/state/ws", summary = "Subscribe to rail group state")
            webSocket("/ws") {
                val uuids = receiveDeserialized<Set<Uuid>>()
                val railGroupStateWSSet = uuids.mapNotNull { uuid ->
                    val railGroup = RailGroupData.railGroupList.find { it.uuid == uuid }
                    if (railGroup != null) RailGroupStateWS(railGroup, this) else null
                }.toSet()
                for (frame in incoming) {
                }
                railGroupStateWSSet.forEach { it.close() }
            }
        }

        authenticate("auth-session") {
            @OpenApiRoute(summary = "Create a rail group", response = RailGroup::class, authenticated = true)
            post {
                val railGroup = RailGroup.create()
                call.respond(railGroup)

                WebCTCCore.INSTANCE.railGroupData.markDirty()
            }

            route("/{RailGroup}") {
                @OpenApiRoute(docPath = "/{RailGroup}", summary = "Delete a rail group", authenticated = true)
                delete {
                    val railGroup = call.getRailGroup() ?: return@delete

                    railGroup.delete()

                    call.respond(HttpStatusCode.OK)

                    WebCTCCore.INSTANCE.railGroupData.markDirty()
                }
                @OpenApiRoute(
                    docPath = "/{RailGroup}",
                    summary = "Update a rail group",
                    request = RailGroup::class,
                    response = RailGroup::class,
                    authenticated = true
                )
                put {
                    val oldRailGroup = call.getRailGroup() ?: return@put
                    val railGroup: RailGroup = call.receive()

                    oldRailGroup.updateBy(railGroup)

                    call.respond(railGroup)

                    WebCTCCore.INSTANCE.railGroupData.markDirty()
                }
            }
            route("ws") {
                @OpenApiRoute(docPath = "/ws/block", summary = "Start block position selection", authenticated = true)
                webSocket("/block") {
                    val uuid = call.sessions.get<WebCTCCore.UserSession>()?.uuid ?: return@webSocket
                    this.initPosSetter("BlockPosSetter", uuid, blockPosConnection, Items.STICK)
                }
                @OpenApiRoute(docPath = "/ws/signal", summary = "Start signal position selection", authenticated = true)
                webSocket("/signal") {
                    val uuid = call.sessions.get<WebCTCCore.UserSession>()?.uuid ?: return@webSocket
                    this.initPosSetter("SignalPosSetter", uuid, signalPosConnection, Items.BLAZE_ROD)
                }

            }
        }
    }
}

private suspend fun ApplicationCall.getFolder(): RailGroupFolder? {
    val uuid = parameters["Folder"]?.let { Uuid.parse(it) }
    val folder = RailGroupData.folderList.find { it.uuid == uuid }
    if (folder == null) respond(HttpStatusCode.NotFound)
    return folder
}

private suspend fun ApplicationCall.getRailGroup(): RailGroup? {
    val uuid = parameters["RailGroup"]?.let { Uuid.parse(it) }
    val railGroup = RailGroupData.railGroupList.find { it.uuid == uuid }
    if (railGroup == null) {
        respond(HttpStatusCode.NotFound)
    }
    return railGroup
}

private suspend fun ApplicationCall.getPosInt(): PosInt? {
    val x = request.queryParameters["x"]?.toIntOrNull()
    val y = request.queryParameters["y"]?.toIntOrNull()
    val z = request.queryParameters["z"]?.toIntOrNull()
    if (x == null || y == null || z == null) {
        respond(HttpStatusCode.BadRequest)
        return null
    }
    return PosInt(x, y, z)
}

suspend fun WebSocketServerSession.initPosSetter(
    itemName: String,
    playerUUID: Uuid,
    connectionList: ConcurrentHashMap<Uuid, Connection?>,
    item: Item
) {
    val thisConnection = Connection(this)
    try {
        val itemStack = ItemStack(item).apply {
            // 1.7.10: an "ench" entry with the unknown id 255 = the enchantment glint without an enchantment; 1.20.1:
            // an "Enchantments" entry with an id that is no enchantment (isEnchanted() true, no effect, no tooltip line)
            tag = CompoundTag().apply {
                put("Enchantments", ListTag().apply {
                    add(CompoundTag().apply {
                        putString("id", "webctc:pos_setter")
                        putShort("lvl", 0)
                    })
                })
            }
            setHoverName(Component.literal(itemName))
        }
        val playerFound = ServerThreadTaskQueue.call {
            val player = WebCTCCore.INSTANCE.server.overworld().players()
                .find { it.uuid == playerUUID.toJavaUuid() }
                ?: return@call false

                if (!player.inventory.items.all {
                        ItemStack.matches(it, itemStack)
                    }) {
                    player.inventory.add(itemStack)
                }
                player.playSoundAtEntity(SoundEvents.PLAYER_LEVELUP, 1.0f, 1.0f)
                player.sendSystemMessage(
                    Component.literal(
                        "${WebCTCCore.IN_CHAT_LOGO} ${WHITE}Click block with $GOLD$itemName ${WHITE}to send pos to the web client."
                    )
                )
                connectionList[playerUUID] = thisConnection
                true
        }

        if (playerFound) {
            for (frame in incoming) {
            }
        }
    } catch (e: Exception) {
        WebCTCCore.LOGGER.error(e.stackTrace.toString())
    }
    connectionList.remove(playerUUID, thisConnection)
}
