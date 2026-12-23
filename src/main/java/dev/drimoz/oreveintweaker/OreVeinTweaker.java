package dev.drimoz.oreveintweaker;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(OreVeinTweaker.MOD_ID)
public class OreVeinTweaker {
    public static final String MOD_ID = "oreveintweaker";

    public OreVeinTweaker() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, VeinConfig.SPEC);
        var bus = FMLJavaModLoadingContext.get().getModEventBus();
        // Blocks are resolved once registries are filled (common setup), then on every config file edit.
        bus.addListener(this::onSetup);
        bus.addListener(this::onReload);

        MinecraftForge.EVENT_BUS.addListener(Census::register);
        MinecraftForge.EVENT_BUS.addListener(VeinCommand::register);
        MinecraftForge.EVENT_BUS.addListener(VeinCommand::onStarted);
        MinecraftForge.EVENT_BUS.addListener(VeinCommand::onTags);
        MinecraftForge.EVENT_BUS.addListener(Strip::register);
        MinecraftForge.EVENT_BUS.addListener(Strip::onTick);
        MinecraftForge.EVENT_BUS.addListener(Strip::onStop);
        // The only client part, and optional: the keys type the strip commands. A server never loads it.
        if (FMLEnvironment.dist == Dist.CLIENT) KeyBinds.register(bus);
        if (DevTools.ENABLED) {
            MinecraftForge.EVENT_BUS.addListener(DevTools::register);
            MinecraftForge.EVENT_BUS.addListener(DevTools::measureToggle);
            MinecraftForge.EVENT_BUS.addListener(DevTools::dimensionCheck);
        }
    }

    private void onSetup(FMLCommonSetupEvent event) {
        VeinRules.rebuild();
    }

    private void onReload(ModConfigEvent.Reloading event) {
        VeinRules.rebuild();
    }
}
