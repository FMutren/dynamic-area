package top.fmutren.dynamic_area.client;

import java.lang.reflect.Method;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 可选模组客户端兼容的统一反射加载入口。
 * 捕获反射与链接错误并交给对应模块的记录器记录，保证兼容加载失败不影响主程序。
 */
@OnlyIn(Dist.CLIENT)
public final class IntegrationLoader {
    private IntegrationLoader() {
    }

    /**
     * 反射加载类并调用其静态无参初始化方法。
     *
     * @param className  待加载的兼容入口类全名
     * @param initMethod 静态无参初始化方法名
     * @param loggerName 记录失败时使用的记录器名称
     */
    public static void loadClientClass(String className, String initMethod, String loggerName) {
        Logger logger = LoggerFactory.getLogger(loggerName);
        try {
            Class<?> clazz = Class.forName(className);
            Method init = clazz.getMethod(initMethod);
            init.invoke(null);
        } catch (ReflectiveOperationException | LinkageError e) {
            logger.error("加载可选兼容类失败：{}#{}", className, initMethod, e);
        }
    }

    /**
     * 反射实例化兼容类并校验其为目标类型。类型不匹配或加载失败时返回 {@code null}。
     *
     * @param className    待实例化的兼容类全名
     * @param expectedType 期望实现或继承的类型
     * @param loggerName   记录失败时使用的记录器名称
     */
    @Nullable
    public static <T> T loadClientInstance(String className, Class<T> expectedType, String loggerName) {
        Logger logger = LoggerFactory.getLogger(loggerName);
        try {
            Object instance = Class.forName(className).getDeclaredConstructor().newInstance();
            if (expectedType.isInstance(instance)) {
                return expectedType.cast(instance);
            }
            logger.error("加载可选兼容类类型不匹配：{}（期望 {}）", className, expectedType.getName());
        } catch (ReflectiveOperationException | LinkageError e) {
            logger.error("实例化可选兼容类失败：{}", className, e);
        }
        return null;
    }
}
