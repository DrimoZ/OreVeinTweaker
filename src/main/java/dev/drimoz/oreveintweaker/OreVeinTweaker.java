package dev.drimoz.oreveintweaker;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;

@Mod(OreVeinTweaker.MOD_ID)
public class OreVeinTweaker {
    public static final String MOD_ID = "oreveintweaker";

    public OreVeinTweaker(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.COMMON, VeinConfig.SPEC);
        // Blocks are resolved once registries are filled (common setup), then on every config file edit.
        modBus.addListener(this::onSetup);
        modBus.addListener(this::onReload);

        NeoForge.EVENT_BUS.addListener(Census::register);
        NeoForge.EVENT_BUS.addListener(VeinCommand::register);
        NeoForge.EVENT_BUS.addListener(VeinCommand::onStarted);
        NeoForge.EVENT_BUS.addListener(Strip::register);
        NeoForge.EVENT_BUS.addListener(Strip::onTick);
        NeoForge.EVENT_BUS.addListener(Strip::onStop);
        // The only client part, and optional: the keys type the strip commands. A server never loads it.
        if (FMLEnvironment.getDist() == Dist.CLIENT) KeyBinds.register(modBus);
        if (DevTools.ENABLED) {
            NeoForge.EVENT_BUS.addListener(DevTools::register);
            NeoForge.EVENT_BUS.addListener(DevTools::measureToggle);
            NeoForge.EVENT_BUS.addListener(DevTools::dimensionCheck);
        }
    }

    private void onSetup(FMLCommonSetupEvent event) {
        VeinRules.rebuild();
    }

    private void onReload(ModConfigEvent.Reloading event) {
        VeinRules.rebuild();
    }
}
