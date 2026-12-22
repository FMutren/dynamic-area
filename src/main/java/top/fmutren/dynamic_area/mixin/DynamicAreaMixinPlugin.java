package top.fmutren.dynamic_area.mixin;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * 条件应用可选兼容 Mixin：未安装 AE2 时不应用 AE2 终端行数 Mixin。
 */
public final class DynamicAreaMixinPlugin implements IMixinConfigPlugin {
    private static final String AE2_MIXIN = "top.fmutren.dynamic_area.mixin.AE2TerminalRowsMixin";
    private static final boolean AE2_PRESENT = isAe2Present();

    private static boolean isAe2Present() {
        ClassLoader loader = DynamicAreaMixinPlugin.class.getClassLoader();
        if (loader.getResource("appeng/client/gui/me/common/MEStorageScreen.class") != null) {
            return true;
        }
        try {
            Class<?> modListClass = Class.forName("net.neoforged.fml.ModList");
            Object modList = modListClass.getMethod("get").invoke(null);
            Object loaded = modListClass.getMethod("isLoaded", String.class).invoke(modList, "ae2");
            return loaded instanceof Boolean present && present;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return !AE2_MIXIN.equals(mixinClassName) || AE2_PRESENT;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
