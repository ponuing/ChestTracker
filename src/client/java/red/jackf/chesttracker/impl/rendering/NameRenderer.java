package red.jackf.chesttracker.impl.rendering;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.math.Axis;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import red.jackf.chesttracker.api.memory.Memory;
import red.jackf.chesttracker.api.memory.MemoryKey;
import red.jackf.chesttracker.api.providers.ProviderUtils;
import red.jackf.chesttracker.impl.config.ChestTrackerConfig;
import red.jackf.chesttracker.impl.memory.MemoryBankAccessImpl;
import red.jackf.chesttracker.impl.memory.MemoryBankImpl;
import red.jackf.chesttracker.impl.memory.MemoryKeyImpl;
import red.jackf.whereisit.client.api.RenderUtils;
import red.jackf.whereisit.config.WhereIsItConfig;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH;

public class NameRenderer {
    private static final Minecraft MC = Minecraft.getInstance();
    private static final int FULL_BRIGHT = 0x00F000F0;
    private static final List<ScheduledLabel> scheduledLabels = new ArrayList<>();
    private static final StagedVertexBuffer STAGED_BUFFER = new StagedVertexBuffer(() -> "ChestTracker", 262144);

    private record ScheduledLabel(Vec3 position, Component text, boolean focused) {}

    /**
     * Collects the label geometry and uploads it. This has to happen <b>before</b> a render pass is
     * opened: 26.3 uses {@code copyToBuffer} for the upload, which the command encoder rejects
     * while a pass is active.
     */
    public static DrawCollector prepareWorld(Camera camera) {
        DrawCollector drawCollector = new DrawCollector();
        renderLabels(camera, drawCollector);
        drawCollector.upload();
        return drawCollector;
    }

    /**
     * Releases the staging buffers. Must be called <b>outside</b> of a render pass: 26.3 creates a
     * fence here, and the command encoder rejects that while a pass is still open.
     */
    public static void endFrame() {
        STAGED_BUFFER.endFrame();
    }

    /**
     * In 26.3 {@link PoseStack#mulPose} no longer accepts a {@link Quaternionf} directly, only a matrix.
     */
    private static void mulPose(PoseStack pose, Quaternionf rotation) {
        pose.mulPose(new Matrix4f().rotation(rotation));
    }

    public static void scheduleLabels() {
        scheduledLabels.clear();

        if (ChestTrackerConfig.INSTANCE.instance().debug.disableContainerNames) return;

        MemoryBankAccessImpl.INSTANCE.getLoadedInternal().ifPresent(bank -> {
            if (bank.getMetadata().getCompatibilitySettings().nameRenderMode == NameRenderMode.DISABLED)
                return;
            bank.getKey(ProviderUtils.getPlayersCurrentKey()).ifPresent(key -> {
                HitResult hitResult = MC.hitResult;
                collectLabels(key, bank, hitResult);
            });
        });
    }

    private static void collectLabels(MemoryKey key, MemoryBankImpl bank, @Nullable HitResult hitResult) {
        @Nullable Memory focused = null;

        if (hitResult instanceof BlockHitResult blockHit && blockHit.getType() != HitResult.Type.MISS) {
            // entity memories are stored under the block the entity was at, which it may have left since
            focused = key.get(blockHit.getBlockPos())
                    .filter(memory -> memory.entityId() == null && memory.hasCustomName())
                    .orElse(null);
        } else if (hitResult instanceof EntityHitResult entityHit && MC.level != null) {
            focused = key.getNamedMemories().values().stream()
                    .filter(memory -> memory.entityId() != null
                            && MemoryKeyImpl.findEntity(MC.level, memory) == entityHit.getEntity())
                    .findFirst()
                    .orElse(null);
        }

        if (bank.getMetadata().getCompatibilitySettings().nameRenderMode == NameRenderMode.FULL) {
            Map<BlockPos, Memory> named = key.getNamedMemories();
            int maxRangeSq = ChestTrackerConfig.INSTANCE.instance().rendering.nameRange *
                    ChestTrackerConfig.INSTANCE.instance().rendering.nameRange;
            Set<BlockPos> alreadyRendering = RenderUtils.getCurrentlyRenderedWithNames();

            for (var entry : named.entrySet()) {
                Memory memory = entry.getValue();
                if (memory == focused) continue;

                Vec3 pos = labelPosition(memory);
                if (pos == null) continue;

                BlockPos blockPos = memory.entityId() == null ? entry.getKey() : BlockPos.containing(pos.subtract(0, 1, 0));
                if (alreadyRendering.contains(blockPos)) continue;
                if (blockPos.distToCenterSqr(MC.player.position()) < maxRangeSq) {
                    Component name = memory.renderName();
                    if (name != null && !isBlockedLabel(name)) {
                        scheduledLabels.add(new ScheduledLabel(pos, name, false));
                    }
                }
            }
        }

        if (focused != null) {
            Component name = focused.renderName();
            Vec3 pos = labelPosition(focused);
            if (name != null && pos != null && !isBlockedLabel(name)) {
                scheduledLabels.add(new ScheduledLabel(pos, name, true));
            }
        }
    }

    /**
     * Where to draw a memory's label, or null to not draw it. Labels of entity memories follow their entity, and are
     * hidden while it isn't around.
     */
    private static @Nullable Vec3 labelPosition(Memory memory) {
        if (memory.entityId() == null) return memory.getCenterPosition().add(0, 1, 0);
        if (!ChestTrackerConfig.INSTANCE.instance().storage.entityMemories || MC.level == null) return null;

        Entity entity = MemoryKeyImpl.findEntity(MC.level, memory);
        if (entity == null) return null;
        return entity.getPosition(MC.getDeltaTracker().getGameTimeDeltaPartialTick(false)).add(0, 1, 0);
    }

    private static boolean isBlockedLabel(Component name) {
        String normalizedName = normalizeLabelText(name.getString());
        if (normalizedName.isEmpty()) return false;

        List<String> blocked = WhereIsItConfig.INSTANCE.instance().getClient().blockedContainerLabelNames;
        if (blocked == null || blocked.isEmpty()) return false;

        for (String blockedName : blocked) {
            if (normalizedName.equals(normalizeLabelText(blockedName))) {
                return true;
            }
        }

        return false;
    }

    private static String normalizeLabelText(@Nullable String value) {
        if (value == null) return "";
        return value.trim().toLowerCase(Locale.ROOT);
    }

    public static boolean hasScheduledLabels() {
        return !scheduledLabels.isEmpty();
    }

    public static void clearScheduledLabels() {
        scheduledLabels.clear();
    }

    public static void renderLabels(Camera camera, DrawCollector drawCollector) {
        if (scheduledLabels.isEmpty()) return;

        if (Minecraft.getInstance().gui.hud.isHidden()){
            scheduledLabels.clear();
            return;
        }

        Vec3 camPos = camera.position();

        PoseStack pose = new PoseStack();
        mulPose(pose, Axis.XP.rotationDegrees(camera.xRot()));
        mulPose(pose, Axis.YP.rotationDegrees(camera.yRot() + 180f));

        scheduledLabels.stream()
                .sorted(Comparator.comparingDouble(label -> -camPos.distanceToSqr(label.position)))
                .forEach(label -> renderLabel(label, pose, camera, camPos, drawCollector));

        scheduledLabels.clear();
    }

    private static void renderLabel(ScheduledLabel label, PoseStack pose, Camera camera, Vec3 camPos, DrawCollector drawCollector) {
        pose.pushPose();

        // Offset from the camera
        final double xOffset = label.position.x - camPos.x;
        final double yOffset = label.position.y + WhereIsItConfig.INSTANCE.instance().getClient().Ypositiontext - camPos.y;
        final double zOffset = label.position.z - camPos.z;
        pose.translate(xOffset, yOffset, zOffset);

        // Additional rotation for billboard
        mulPose(pose, Axis.YP.rotationDegrees(-camera.yRot()));
        mulPose(pose, Axis.XP.rotationDegrees(camera.xRot()));

        // Scale
        float scale = 0.025f * WhereIsItConfig.INSTANCE.instance().getClient().containerNameLabelScale;
        pose.scale(-scale, -scale, scale);

        Matrix4f matrix = pose.last().pose();
        Font font = MC.font;
        int width = font.width(label.text);
        float x = -width / 2f;

        // Background
        int bgColour = ((int)(MC.options.getBackgroundOpacity(0.25F) * 255F)) << 24;
        if (bgColour != 0) {
            TextRenderable background = font.prepareBackground(x - 1, -1f, x + width, 10f, bgColour);
            VertexConsumer bgBuffer = drawCollector.getBuffer(background.renderType(SEE_THROUGH));
            background.render(matrix, bgBuffer, FULL_BRIGHT, false);
        }

        // Text
        Font.PreparedText preparedText = Minecraft.getInstance().font.prepareText(
                label.text.getVisualOrderText(),
                x,
                0,
                0xFFFFFFFF,
                false,
                false,
                0
        );

        preparedText.visit(new Font.GlyphVisitor() {
            @Override
            public void acceptRenderable(TextRenderable renderable) {
                VertexConsumer buffer = drawCollector.getBuffer(renderable.renderType(SEE_THROUGH));
                renderable.render(matrix, buffer, FULL_BRIGHT, false);
            }
        });

        pose.popPose();
    }
    public static final class DrawCollector {
        private final List<StagedVertexBuffer.Draw> draws = new ArrayList<>();
        private final List<PreparedRenderType> preparedRenderTypes = new ArrayList<>();
        @Nullable private RenderType lastRenderType;
        @Nullable private StagedVertexBuffer.Draw lastDraw;

        private VertexConsumer getBuffer(RenderType renderType) {
            if (lastDraw == null || lastRenderType != renderType || !renderType.canConsolidateConsecutiveGeometry()) {
                lastDraw = createDraw(renderType);
                lastRenderType = renderType;
            }

            return STAGED_BUFFER.getVertexBuilder(lastDraw);
        }

        private StagedVertexBuffer.Draw createDraw(RenderType renderType) {
            PreparedRenderType preparedRenderType = renderType.prepare();
            VertexSorting quadSorting = renderType.sortOnUpload() ? RenderSystem.getProjectionType().vertexSorting() : null;
            StagedVertexBuffer.Draw draw = STAGED_BUFFER.appendDraw(renderType.format(), renderType.primitiveTopology(), quadSorting);
            draws.add(draw);
            preparedRenderTypes.add(preparedRenderType);
            return draw;
        }

        private void upload() {
            STAGED_BUFFER.upload();
        }

        public boolean hasDraws() {
            return !draws.isEmpty();
        }

        /**
         * Draws the collected geometry. Only {@code drawFromBuffer} is allowed in here, no uploads.
         */
        public void draw(RenderPass renderPass) {
            for (int i = 0; i < draws.size(); i++) {
                StagedVertexBuffer.ExecuteInfo executeInfo = STAGED_BUFFER.getExecuteInfo(draws.get(i));
                if (executeInfo != null) {
                    preparedRenderTypes.get(i).drawFromBuffer(executeInfo, renderPass);
                }
            }
        }
    }
}
