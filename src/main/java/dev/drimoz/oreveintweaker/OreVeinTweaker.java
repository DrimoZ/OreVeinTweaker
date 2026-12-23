package dev.drimoz.oreveintweaker;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.loading.FMLEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(OreVeinTweaker.MOD_ID)
public class OreVeinTweaker {
    public static final String MOD_ID = "oreveintweaker";
    static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

    public OreVeinTweaker(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.COMMON, VeinConfig.SPEC);

        // The rules name blocks, so they need the registries (common setup) and the block tags (a world's datapacks).
        modBus.addListener((FMLCommonSetupEvent event) -> VeinRules.rebuild());
        modBus.addListener((ModConfigEvent.Reloading event) -> VeinRules.rebuild());
        NeoForge.EVENT_BUS.addListener(OreVeinTweaker::onTagsUpdated);
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> VeinRules.checkWorld(event.getServer()));

        NeoForge.EVENT_BUS.addListener(VeinCommand::register);
        NeoForge.EVENT_BUS.addListener(CensusCommand::register);
        NeoForge.EVENT_BUS.addListener(StripCommand::register);
        NeoForge.EVENT_BUS.addListener(StripCommand::onServerTick);
        NeoForge.EVENT_BUS.addListener(StripCommand::onServerStopping);
        if (FMLEnvironment.dist == Dist.CLIENT) KeyBinds.register(modBus);
        if (DevTools.ENABLED) DevTools.register();
    }

    private static void onTagsUpdated(TagsUpdatedEvent event) {
        if (event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) VeinRules.rebuild();
    }
}
