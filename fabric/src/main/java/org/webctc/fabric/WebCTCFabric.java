package org.webctc.fabric;

import net.fabricmc.api.ModInitializer;
import org.webctc.WebCTCCore;

/** Fabric entrypoint (Java: no Kotlin language adapter needed, the jar carries its own relocated Kotlin) */
public final class WebCTCFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        WebCTCCore.INSTANCE.init();
    }
}
