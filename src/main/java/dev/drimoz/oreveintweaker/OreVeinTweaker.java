package dev.drimoz.oreveintweaker;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(OreVeinTweaker.MOD_ID)
public class OreVeinTweaker {
    public static final String MOD_ID = "oreveintweaker";
    static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

    public OreVeinTweaker() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, VeinConfig.SPEC);

        // The rules name blocks, so they need the registries (common setup) and the block tags (a world's datapacks).
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        modBus.addListener((FMLCommonSetupEvent event) -> VeinRules.rebuild());
        modBus.addListener((ModConfigEvent.Reloading event) -> VeinRules.rebuild());
        MinecraftForge.EVENT_BUS.addListener(OreVeinTweaker::onTagsUpdated);
        MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent event) -> VeinRules.checkWorld(event.getServer()));

        MinecraftForge.EVENT_BUS.addListener(VeinCommand::register);
        MinecraftForge.EVENT_BUS.addListener(CensusCommand::register);
        MinecraftForge.EVENT_BUS.addListener(StripCommand::register);
        MinecraftForge.EVENT_BUS.addListener(StripCommand::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(StripCommand::onServerStopping);
        if (FMLEnvironment.dist == Dist.CLIENT) KeyBinds.register(modBus);
        if (DevTools.ENABLED) DevTools.register();
    }

    private static void onTagsUpdated(TagsUpdatedEvent event) {
        if (event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) VeinRules.rebuild();
    }
}
