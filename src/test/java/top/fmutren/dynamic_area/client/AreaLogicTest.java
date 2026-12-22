package top.fmutren.dynamic_area.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import net.minecraft.resources.ResourceLocation;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.api.AreaCanvas;
import top.fmutren.dynamic_area.api.AreaContent;
import top.fmutren.dynamic_area.api.AreaDraw;
import top.fmutren.dynamic_area.api.AreaMeasureContext;
import top.fmutren.dynamic_area.api.AreaSize;
import top.fmutren.dynamic_area.api.DynamicAreaApi;

/**
 * 不启动 Minecraft 的确定性回归测试，由标准 JUnit4 test 任务运行并接入 check/build。
 * 测试不依赖墙钟、不依赖本地可选模组 JAR，并在结束后恢复全局 API backend 与管理器状态。
 */
public class AreaLogicTest {
    private Object savedBackend;

    @Before
    public void saveBackendAndResetState() throws Exception {
        Field field = DynamicAreaApi.class.getDeclaredField("BACKEND");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        AtomicReference<Object> reference = (AtomicReference<Object>) field.get(null);
        this.savedBackend = reference.get();
        AreaManager.INSTANCE.clear();
        AreaManager.INSTANCE.resetClock();
    }

    @After
    public void restoreGlobalState() throws Exception {
        AreaManager.INSTANCE.clear();
        AreaManager.INSTANCE.resetClock();
        Field field = DynamicAreaApi.class.getDeclaredField("BACKEND");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        AtomicReference<Object> reference = (AtomicReference<Object>) field.get(null);
        reference.set(this.savedBackend);
    }

    @Test
    public void areaDrawMathAndEasing() {
        assertEquals(5.0F, AreaDraw.clamp(5.0F, 0.0F, 10.0F), 1.0E-6F);
        assertEquals(0.0F, AreaDraw.clamp(-1.0F, 0.0F, 10.0F), 1.0E-6F);
        assertEquals(10.0F, AreaDraw.clamp(20.0F, 0.0F, 10.0F), 1.0E-6F);
        assertEquals(2.5F, AreaDraw.lerp(0.0F, 10.0F, 0.25F), 1.0E-6F);
        assertEquals(0.0F, AreaDraw.smoothstep(0.0F), 1.0E-6F);
        assertEquals(0.5F, AreaDraw.smoothstep(0.5F), 1.0E-6F);
        assertEquals(1.0F, AreaDraw.smoothstep(1.0F), 1.0E-6F);
        assertEquals(1.0F, AreaDraw.easeInCubic(1.0F), 1.0E-6F);
        assertEquals(0.0F, AreaDraw.easeOutCubic(0.0F), 1.0E-6F);
        assertEquals(0x80112233, AreaDraw.withAlpha(0xFF112233, 0.5F));
    }

    @Test
    public void ringAnimatorUsesInjectedClock() {
        RingAnimator direct = new RingAnimator(() -> 0L);
        assertEquals(42.0F, direct.update(42.0F, false), 1.0E-6F);
        assertEquals(100.0F, direct.update(150.0F, false), 1.0E-6F);
        assertEquals(0.0F, direct.update(-10.0F, false), 1.0E-6F);

        AtomicLong now = new AtomicLong(0L);
        RingAnimator eased = new RingAnimator(now::get);
        float initial = eased.update(50.0F, true);
        assertTrue(initial >= 0.0F && initial < 1.0F);
        now.set(1_000L);
        assertEquals(50.0F, eased.update(50.0F, true), 0.01F);

        now.set(2_000L);
        RingAnimator retarget = new RingAnimator(now::get);
        retarget.update(100.0F, true);
        now.set(2_100L);
        retarget.update(50.0F, true);
        now.set(3_000L);
        assertEquals(50.0F, retarget.update(50.0F, true), 0.01F);

        assertEquals(0.0F, RingAnimator.bezierEase(0.0F), 1.0E-6F);
        assertEquals(1.0F, RingAnimator.bezierEase(1.0F), 1.0E-6F);
        float prev = -1.0F;
        for (int i = 0; i <= 20; i++) {
            float y = RingAnimator.bezierEase(i / 20.0F);
            assertTrue(y >= prev - 1.0E-4F);
            prev = y;
        }
    }

    @Test
    public void areaEntryLifecycle() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("dynamic_area", "self_test");
        AreaEntry entry = new AreaEntry(id, null, 1000L, 2000L);
        assertEquals(id, entry.id);
        assertEquals(500L, entry.ageMs(1500L));
        assertEquals(0L, entry.ageMs(500L));
        assertFalse(entry.isExpired(1999L));
        assertTrue(entry.isExpired(2000L));
        assertTrue(entry.queued.isEmpty());
        assertEquals(0xFFFFFFFF, entry.apiRingColor);
        assertEquals(-1L, entry.sideRemovingSinceMs);
        AreaEntry forever = new AreaEntry(id, null, 0L, Long.MAX_VALUE);
        assertFalse(forever.isExpired(Long.MAX_VALUE));
    }

    @Test
    public void dynamicAreaApiDelegatesAndRespectsThreadRules() {
        FakeBackend fake = new FakeBackend();
        DynamicAreaApi.setBackend(fake);
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("dynamic_area", "api_test");
        ResourceLocation other = ResourceLocation.fromNamespaceAndPath("dynamic_area", "other");
        fake.mainId = id;

        assertTrue(DynamicAreaApi.isMain(id));
        assertFalse(DynamicAreaApi.isMain(other));
        assertEquals(id, DynamicAreaApi.currentMainId());
        assertFalse(DynamicAreaApi.isMainLocked());
        assertTrue(DynamicAreaApi.removeImmediately(id));
        assertTrue(fake.calls.contains("removeImmediately:" + id));
        assertTrue(DynamicAreaApi.cancelRemove(id));
        assertTrue(fake.calls.contains("cancelRemove:" + id));
        DynamicAreaApi.setProgress(id, 0x112233, 50.0F);
        assertTrue(fake.calls.contains("setProgress:" + id + ":112233:50.0"));
        DynamicAreaApi.clearProgress(id);
        assertTrue(fake.calls.contains("clearProgress:" + id));

        fake.onThread = false;
        int before = fake.scheduled.size();
        assertFalse(DynamicAreaApi.removeImmediately(id));
        assertFalse(DynamicAreaApi.cancelRemove(id));
        DynamicAreaApi.setProgress(id, 0xFFFFFF, 10.0F);
        assertEquals(before + 3, fake.scheduled.size());
        assertFalse(DynamicAreaApi.isMain(id));
        assertNull(DynamicAreaApi.currentMainId());
        fake.scheduled.forEach(Runnable::run);
        assertTrue(fake.calls.contains("removeImmediately:" + id));
        assertTrue(fake.calls.contains("cancelRemove:" + id));
        assertTrue(fake.calls.stream().anyMatch(c -> c.startsWith("setProgress:" + id)));
    }

    @Test
    public void managerShowClearSideQueueAndRemove() {
        AreaManager manager = AreaManager.INSTANCE;
        ResourceLocation a = id("queue_a");
        ResourceLocation b = id("queue_b");
        ResourceLocation sideId = id("queue_side");

        manager.show(testContent(a, AreaContent.Presentation.NORMAL, 5000L));
        assertTrue(manager.isShowing(a));
        assertTrue(manager.isMain(a));
        manager.show(testContent(b, AreaContent.Presentation.NORMAL, 5000L));
        assertTrue(manager.isShowing(a));
        assertTrue(manager.isMain(b));

        manager.clear();
        assertFalse(manager.isShowing());
        assertNull(manager.currentMainId());

        manager.show(testContent(sideId, AreaContent.Presentation.SIDE_QUEUE, 5000L));
        assertTrue(manager.isShowing(sideId));
        assertFalse(manager.isMain(sideId));
        assertTrue(manager.removeImmediately(sideId));
        assertFalse(manager.isShowing(sideId));

        manager.show(testContent(a, AreaContent.Presentation.NORMAL, 5000L));
        manager.hide();
        assertTrue(manager.isMain(a));
        assertTrue(manager.cancelRemove(a));
        assertTrue(manager.removeImmediately(a));
        assertFalse(manager.isShowing(a));
    }

    @Test
    public void managerExpiresAndAdvancesSameIdFifoDeterministically() {
        AtomicLong now = new AtomicLong(0L);
        AreaManager manager = AreaManager.INSTANCE;
        manager.setClock(now::get);
        ResourceLocation id = id("fifo");
        AtomicLong firstShows = new AtomicLong();
        AtomicLong secondShows = new AtomicLong();

        manager.show(testContent(id, AreaContent.Presentation.NORMAL, 1000L, firstShows::incrementAndGet));
        manager.show(testContent(id, AreaContent.Presentation.NORMAL, 5000L, secondShows::incrementAndGet));
        assertTrue(manager.isShowing(id));
        assertEquals(1L, firstShows.get());
        assertEquals(0L, secondShows.get());

        now.set(1500L);
        manager.tick();
        assertTrue(manager.isShowing(id));
        assertEquals(1L, firstShows.get());
        assertEquals(1L, secondShows.get());

        now.set(10_000L);
        manager.tick();
        now.set(20_000L);
        manager.tick();
        assertFalse(manager.isShowing(id));
    }

    @Test
    public void managerNavigationAndPendingShowCompleteWithInjectedClock() {
        AtomicLong now = new AtomicLong(0L);
        AreaManager manager = AreaManager.INSTANCE;
        manager.setClock(now::get);
        ResourceLocation a = id("nav_a");
        ResourceLocation b = id("nav_b");
        manager.show(testContent(a, AreaContent.Presentation.NORMAL, 0L));
        manager.show(testContent(b, AreaContent.Presentation.NORMAL, 0L));
        now.addAndGet(10_000L);
        manager.tick();

        assertTrue("navigateLeft should start transition", manager.navigateLeft());
        now.addAndGet(10_000L);
        manager.tick();
        assertTrue(manager.isMain(a));
        assertTrue("navigateRight should start transition", manager.navigateRight());
        now.addAndGet(10_000L);
        manager.tick();
        assertTrue(manager.isMain(b));

        ResourceLocation c = id("pending_c");
        manager.hide();
        manager.show(testContent(c, AreaContent.Presentation.NORMAL, 0L));
        assertTrue(manager.isShowing(c));
        now.addAndGet(20_000L);
        manager.tick();
        assertTrue(manager.isShowing(c));
    }

    @Test
    public void presentationSwitchMovesContentAndExceptionFallsBack() {
        AtomicLong now = new AtomicLong(0L);
        AreaManager manager = AreaManager.INSTANCE;
        manager.setClock(now::get);
        MutablePresentation content = new MutablePresentation(id("presentation"), AreaContent.Presentation.SIDE_QUEUE);
        manager.show(content);
        manager.tick();
        assertTrue(manager.isShowing(content.id()));
        assertFalse(manager.isMain(content.id()));

        content.presentation = AreaContent.Presentation.NORMAL;
        manager.tick();
        assertTrue(manager.isMain(content.id()));

        ResourceLocation throwingId = id("throwing_presentation");
        AreaContent throwing = new AreaContent() {
            @Override
            public ResourceLocation id() {
                return throwingId;
            }

            @Override
            public Presentation presentation() {
                throw new IllegalStateException("boom");
            }

            @Override
            public AreaSize measure(AreaMeasureContext context) {
                return new AreaSize(160.0F, 30.0F);
            }

            @Override
            public void render(AreaCanvas canvas) {
            }
        };
        manager.show(throwing);
        assertTrue(manager.isShowing(throwingId));
        assertTrue(manager.isMain(throwingId));
    }

    @Test
    public void configSnapshotInjectionIsIsolatedAndUsedByManager() {
        Config.Values previous = Config.replaceValues(new Config.Values());
        try {
            Config.Values custom = new Config.Values();
            custom.enabled = true;
            custom.defaultDurationMs = 100;
            custom.disablePotionMainIsland = true;
            custom.alwaysShowPotionIslands = true;
            Config.replaceValues(custom);
            assertTrue(Config.values().enabled);
            assertEquals(100, Config.values().defaultDurationMs);
            assertTrue(Config.potionSideQueueEnabled());

            AtomicLong now = new AtomicLong(0L);
            AreaManager manager = AreaManager.INSTANCE;
            manager.setClock(now::get);
            ResourceLocation id = id("config_snapshot");
            manager.show(testContent(id, AreaContent.Presentation.NORMAL, -1L));
            assertTrue(manager.isShowing(id));
            now.set(150L);
            manager.tick();
            now.addAndGet(1000L);
            manager.tick();
            assertFalse(manager.isShowing(id));
        } finally {
            Config.replaceValues(previous);
        }
    }

    @Test
    public void ensureShowingRebuildsIntegrationContentAfterExternalClear() {
        FakeBackend fake = new FakeBackend();
        DynamicAreaApi.setBackend(fake);
        ResourceLocation id = id("self_heal");
        AreaContent content = testContent(id, AreaContent.Presentation.NORMAL, 0L);

        assertTrue(ClientAreaInternals.ensureShowing(content));
        assertTrue(fake.showing.contains(id));
        assertFalse(ClientAreaInternals.ensureShowing(content));

        fake.simulateExternalClear();
        assertFalse(fake.showing.contains(id));
        assertTrue(ClientAreaInternals.ensureShowing(content));
        assertTrue(fake.showing.contains(id));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("dynamic_area", path);
    }

    private static AreaContent testContent(ResourceLocation id, AreaContent.Presentation presentation, long durationMs) {
        return testContent(id, presentation, durationMs, () -> {
        });
    }

    private static AreaContent testContent(ResourceLocation id, AreaContent.Presentation presentation,
                                            long durationMs, Runnable onShow) {
        return new AreaContent() {
            @Override
            public ResourceLocation id() {
                return id;
            }

            @Override
            public Presentation presentation() {
                return presentation;
            }

            @Override
            public long displayDurationMs() {
                return durationMs;
            }

            @Override
            public void onShow() {
                onShow.run();
            }

            @Override
            public AreaSize measure(AreaMeasureContext context) {
                return new AreaSize(160.0F, 30.0F);
            }

            @Override
            public void render(AreaCanvas canvas) {
            }
        };
    }

    private static final class MutablePresentation implements AreaContent {
        private final ResourceLocation id;
        private AreaContent.Presentation presentation;

        private MutablePresentation(ResourceLocation id, AreaContent.Presentation presentation) {
            this.id = id;
            this.presentation = presentation;
        }

        @Override
        public ResourceLocation id() {
            return this.id;
        }

        @Override
        public Presentation presentation() {
            return this.presentation;
        }

        @Override
        public AreaSize measure(AreaMeasureContext context) {
            return new AreaSize(160.0F, 30.0F);
        }

        @Override
        public void render(AreaCanvas canvas) {
        }
    }

    private static final class FakeBackend implements DynamicAreaApi.Backend {
        boolean onThread = true;
        ResourceLocation mainId;
        final List<String> calls = new ArrayList<>();
        final List<Runnable> scheduled = new ArrayList<>();
        final Set<ResourceLocation> showing = new HashSet<>();

        @Override
        public boolean isOnClientThread() {
            return this.onThread;
        }

        @Override
        public void execute(Runnable task) {
            this.scheduled.add(task);
        }

        @Override
        public void show(AreaContent content) {
            this.calls.add("show:" + content.id());
            this.showing.add(content.id());
        }

        @Override
        public void hide() {
            this.calls.add("hide");
        }

        @Override
        public void clear() {
            this.calls.add("clear");
            this.showing.clear();
            this.mainId = null;
        }

        void simulateExternalClear() {
            this.showing.clear();
            this.mainId = null;
        }

        @Override
        public boolean isShowing() {
            return !this.showing.isEmpty();
        }

        @Override
        public boolean isExpanded() {
            return false;
        }

        @Override
        public boolean setExpanded(boolean expanded) {
            return true;
        }

        @Override
        public boolean toggleExpanded() {
            return true;
        }

        @Override
        public int reload() {
            return 0;
        }

        @Override
        public void setProgress(int color, float percent) {
            this.calls.add("setProgress:" + color + ":" + percent);
        }

        @Override
        public void clearProgress() {
            this.calls.add("clearProgress");
        }

        @Override
        public boolean remove(ResourceLocation id) {
            this.calls.add("remove:" + id);
            this.showing.remove(id);
            if (id != null && id.equals(this.mainId)) {
                this.mainId = null;
            }
            return true;
        }

        @Override
        public boolean isShowing(ResourceLocation id) {
            return id != null && this.showing.contains(id);
        }

        @Override
        public boolean removeImmediately(ResourceLocation id) {
            this.calls.add("removeImmediately:" + id);
            return true;
        }

        @Override
        public boolean isMain(ResourceLocation id) {
            return id != null && id.equals(this.mainId);
        }

        @Override
        public ResourceLocation currentMainId() {
            return this.mainId;
        }

        @Override
        public boolean cancelRemove(ResourceLocation id) {
            this.calls.add("cancelRemove:" + id);
            return true;
        }

        @Override
        public boolean isMainLocked() {
            return false;
        }

        @Override
        public void setProgress(ResourceLocation id, int color, float percent) {
            this.calls.add("setProgress:" + id + ":" + Integer.toHexString(color) + ":" + percent);
        }

        @Override
        public void clearProgress(ResourceLocation id) {
            this.calls.add("clearProgress:" + id);
        }
    }
}
