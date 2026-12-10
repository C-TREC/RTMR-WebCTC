package org.webctc.forge;

import dev.architectury.platform.forge.EventBuses;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.webctc.WebCTCCore;

/**
 * Forge mod "webctc" (javafml: no Kotlin for Forge needed, the jar carries its own relocated Kotlin). Same init as the
 * Fabric entrypoint: WebCTC registers no game content, only Architectury events (server lifecycle / tick, block break,
 * right click, commands).
 */
@Mod(WebCTCCore.MODID)
public final class WebCTCForge {
    public WebCTCForge() {
        EventBuses.registerModEventBus(WebCTCCore.MODID, FMLJavaModLoadingContext.get().getModEventBus());
        WebCTCCore.INSTANCE.init();
    }
}
