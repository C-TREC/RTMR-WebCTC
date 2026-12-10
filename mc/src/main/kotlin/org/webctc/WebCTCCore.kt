package org.webctc

import dev.architectury.event.events.common.CommandRegistrationEvent
import dev.architectury.event.events.common.LifecycleEvent
import dev.architectury.platform.Platform
import io.ktor.serialization.kotlinx.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.compression.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.sessions.*
import io.ktor.server.websocket.*
import kotlinx.serialization.Serializable
import net.minecraft.ChatFormatting.*
import net.minecraft.server.MinecraftServer
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.webctc.cache.RuntimeSnapshotData
import org.webctc.cache.auth.CredentialData
import org.webctc.cache.rail.RailCacheData
import org.webctc.cache.signal.SignalCacheData
import org.webctc.cache.tecon.TeConData
import org.webctc.cache.waypoint.WayPointCacheData
import org.webctc.command.CommandRailGroup
import org.webctc.command.CommandWebCTC
import org.webctc.common.types.kotlinxJson
import org.webctc.compat.KtorResourceClassLoader
import org.webctc.compat.LegacyConfiguration
import org.webctc.compat.loadOrCreateData
import org.webctc.plugin.PluginManager
import org.webctc.plugin.webauthn.WebAuthnChallenge
import org.webctc.railgroup.RailGroupData
import org.webctc.router.AuthRouter
import org.webctc.router.RouterManager
import org.webctc.router.SpaRouter
import org.webctc.router.api.*
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

/**
 * The mod (1.7.10: the @Mod class). [init] is called by the loader entrypoints (fabric/, forge/); the FML events of the
 * 1.7.10 version are Architectury events here: preInit + init = [init], FMLServerStartingEvent (commands) =
 * CommandRegistrationEvent, FMLServerStartedEvent = SERVER_STARTED, FMLServerStoppingEvent = SERVER_STOPPING.
 */
class WebCTCCore {
    lateinit var server: MinecraftServer
    lateinit var applicationEngine: EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration>
    lateinit var railData: RailCacheData
    lateinit var signalData: SignalCacheData
    lateinit var wayPointData: WayPointCacheData
    lateinit var credentialData: CredentialData
    lateinit var railGroupData: RailGroupData
    lateinit var teConData: TeConData

    fun init() {
        preInit()
        initRouters()
        CommandRegistrationEvent.EVENT.register { dispatcher, _, _ ->
            CommandWebCTC.register(dispatcher)
            CommandRailGroup.register(dispatcher)
        }
        LifecycleEvent.SERVER_STARTED.register(::onServerStart)
        LifecycleEvent.SERVER_STOPPING.register(::onServerStop)
    }

    private fun preInit() {
        WebCTCConfig.preInit(LegacyConfiguration(Platform.getConfigFolder().resolve("$MODID.cfg").toFile()))

        WebCTCEventHandler().register()
    }

    private fun initRouters() {
        PluginManager.registerPlugin {
            install(Compression)
            install(WebSockets) {
                pingPeriod = 15.seconds
                timeout = 5.seconds
                contentConverter = KotlinxWebsocketSerializationConverter(kotlinxJson)
            }
            install(ContentNegotiation) {
                json(kotlinxJson)
            }
            install(Sessions) {
                // Keep the authenticated session in the encrypted cookie itself so
                // it survives a process restart.  The encryption/signing keys are
                // generated once and persisted in WebCTC.cfg.
                cookie<UserSession>("user-session") {
                    cookie.path = "/"
                    cookie.maxAgeInSeconds = 60 * 60 * 6
                    transform(
                        SessionTransportTransformerEncrypt(
                            WebCTCConfig.sessionEncryptKey,
                            WebCTCConfig.sessionSignKey
                        )
                    )
                }
                cookie<WebAuthnChallenge>("webauthn-challenge", SessionStorageMemory()) {
                    transform(
                        SessionTransportTransformerEncrypt(
                            WebCTCConfig.sessionEncryptKey,
                            WebCTCConfig.sessionSignKey
                        )
                    )
                }
            }
            install(Authentication) {
                session<UserSession>("auth-session") {
                    validate { session ->
                        if (session.uuid.toString().isNotEmpty()) session else null
                    }
                    challenge {
                        call.respondRedirect("/login")
                    }
                }
            }
        }

        RouterManager.registerRouter("/", SpaRouter())
        RouterManager.registerRouter("/api", ApiRouter())
        RouterManager.registerRouter("/api/formations", FormationsRouter())
        RouterManager.registerRouter("/api/trains", TrainsRouter())
        RouterManager.registerRouter("/api/rails", RailRouter())
        RouterManager.registerRouter("/api/signals", SignalRouter())
        RouterManager.registerRouter("/api/waypoints", WayPointRouter())
        RouterManager.registerRouter("/api/railgroups", RailGroupRouter())
        RouterManager.registerRouter("/api/tecons", TeConRouter())
        RouterManager.registerRouter("/auth", AuthRouter())
    }

    @Serializable
    data class UserSession(val id: String, val uuid: Uuid) : Principal

    private fun onServerStart(server: MinecraftServer) {
        this.server = server
        // 1.7.10 world.mapStorage = the overworld's data folder (<world>/data), same file names
        val world = server.overworld()

        this.railData = world.loadOrCreateData("webctc_railcache_v2", ::RailCacheData)
        RailCacheData.publishSnapshot()
        this.signalData = world.loadOrCreateData("webctc_signalcache_v2", ::SignalCacheData)
        this.wayPointData = world.loadOrCreateData("webctc_waypointcache", ::WayPointCacheData)
        this.credentialData = world.loadOrCreateData("webctc_webauthn_credential", ::CredentialData)
        this.railGroupData = world.loadOrCreateData("webctcex_railgroup", ::RailGroupData)
        this.teConData = world.loadOrCreateData("webctc_tecon", ::TeConData)

        // Ktor reads the frontend through the environment's class loader (see KtorResourceClassLoader)
        val environment = applicationEnvironment { classLoader = KtorResourceClassLoader(WebCTCCore::class.java.classLoader) }
        this.applicationEngine = embeddedServer(Netty, environment, { connector { port = WebCTCConfig.portNumber } }) {
            PluginManager.pluginList.forEach { it(this) }
            routing {
                RouterManager.routerMap.forEach { (path, router) -> route(path, router.install(this)) }
            }
        }.start()
        started = true
    }

    private fun onServerStop(server: MinecraftServer) {
        if (!started) return
        started = false
        applicationEngine.stop()
        RuntimeSnapshotData.clear()
        railData.markDirty()
        signalData.markDirty()
        credentialData.markDirty()
        // the data files are written by the world save that follows SERVER_STOPPING (1.7.10: saveAllData here)
    }

    /** true while the web server runs (between SERVER_STARTED and SERVER_STOPPING) */
    @Volatile
    var started = false
        private set

    companion object {
        const val MODID = "webctc"
        const val VERSION = "1.2.2"

        @JvmField
        val LOGGER: Logger = LoggerFactory.getLogger("WebCTC")

        val IN_CHAT_LOGO = "${GRAY}[${GREEN}Web${WHITE}CTC${GRAY}]"

        @JvmField
        val INSTANCE = WebCTCCore()
    }
}
