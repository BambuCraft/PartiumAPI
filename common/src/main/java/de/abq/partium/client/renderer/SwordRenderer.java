package de.abq.partium.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import de.abq.partium.Partium;
import de.abq.partium.client.model.DynamicItemModel;
import de.abq.partium.common.data_components.PartiumDataComponents;
import de.abq.partium.common.data_components.PartsComponents;
import de.abq.partium.common.data_components.parts.BladePart;
import de.abq.partium.common.data_components.parts.ModelPart;
import de.abq.partium.common.item.PartiumSwordItem;
import de.abq.partium.util.CheckedResourceLocation;
import de.abq.partium.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.DefaultedItemGeoModel;
import software.bernie.geckolib.renderer.GeoItemRenderer;

import java.util.Map;

public class SwordRenderer extends GeoItemRenderer<PartiumSwordItem> {
    public static final String ANCHOR_ROOT = "bb_main";

    /** Offset applied to the joint pivots while syncing them from the grip model to the root model. */
    private static final float JOINT_OFFSET_X = 0.13f;
    private static final float JOINT_OFFSET_Y = -0.13f;
    private static final float JOINT_OFFSET_Z = 0.5f;

    /** The white blade glow texture, so the GUI color indicator is not tinted by a part texture. */
    private static final RenderType GUI_INDICATOR_RENDER_TYPE = RenderType.entityTranslucentEmissive(
            ResourceLocation.fromNamespaceAndPath(Partium.MOD_ID, "textures/misc/lightsaber_blade_glow.png"));

    /**
     * Caches everything derived from the currently rendered {@link PartsComponents} so expensive
     * lookups (resource checks, model baking, blade conversion) only happen when the stack changes.
     */
    private static final class RenderCache {
        private ResourceLocation textureLocation;
        private RenderType renderType;

        private PartsComponents partsComponents;
        private Map<String, BladePart> bladesData;
        private ModelPart emitterData;
        private ModelPart guardData;
        private ModelPart gripData;
        private ModelPart pommelData;

        private DynamicItemModel<PartiumSwordItem> gripModel;
        private ResourceLocation gripModelResource;
        private boolean gripModelExists;
        private RenderType gripRenderType;

        private BakedGeoModel rootModel;

        private void invalidate() {
            textureLocation = null;
            renderType = null;

            partsComponents = null;
            bladesData = null;
            emitterData = null;
            guardData = null;
            gripData = null;
            pommelData = null;

            gripModel = null;
            gripModelResource = null;
            gripModelExists = false;
            gripRenderType = null;

            rootModel = null;
        }
    }

    public static boolean isReloading = false;

    private final RenderCache renderCache = new RenderCache();

    private final BladeRenderLayer bladeRenderLayer = new BladeRenderLayer(this);
    private final ModelRenderLayer<PartiumSwordItem> emitterRenderLayer = new ModelRenderLayer<>(this, "emitter");
    private final ModelRenderLayer<PartiumSwordItem> pommelRenderLayer = new ModelRenderLayer<>(this, "pommel");
    private final ModelRenderLayer<PartiumSwordItem> guardRenderLayer = new ModelRenderLayer<>(this, "guard");

    public SwordRenderer() {
        super(new DefaultedItemGeoModel<>(Partium.path("base")));
        addRenderLayer(emitterRenderLayer);
        addRenderLayer(guardRenderLayer);
        addRenderLayer(pommelRenderLayer);
        addRenderLayer(bladeRenderLayer);
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext transformType, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        if (isReloading) {
            super.renderByItem(stack, transformType, poseStack, bufferSource, packedLight, packedOverlay);
            renderCache.invalidate();
            return;
        }

        this.animatable = (PartiumSwordItem) stack.getItem();
        this.currentItemStack = stack;
        this.renderPerspective = transformType;
        float partialTick = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
        boolean isGui = transformType == ItemDisplayContext.GUI;

        ResourceLocation textureLocation = getTextureLocation(animatable);
        if (renderCache.textureLocation != textureLocation) {
            renderCache.textureLocation = textureLocation;
            renderCache.renderType = getRenderType(animatable, textureLocation, bufferSource, partialTick);
        }
        if (renderCache.renderType == null) {
            Partium.LOG.warn("renderType == null");
            return;
        }

        PartsComponents parts = stack.getComponents().get(PartiumDataComponents.SWORD_PARTS);
        if (renderCache.partsComponents != parts) {
            renderCache.partsComponents = parts;

            if (parts == null) {
                Partium.LOG.warn("parts == null");
                return;
            }

            renderCache.bladesData = BladePart.into(parts.blades());
            renderCache.emitterData = parts.emitter();
            renderCache.guardData = parts.guard();
            renderCache.gripData = parts.grip();
            renderCache.pommelData = parts.pommel();

            if (renderCache.gripModel == null)
                renderCache.gripModel = new DynamicItemModel<>(renderCache.gripData.model());
            else
                renderCache.gripModel.setResourceLocation(renderCache.gripData.model());
            renderCache.gripModelResource = renderCache.gripModel.getModelResource(animatable, this);
            renderCache.gripModelExists = CheckedResourceLocation.exists(renderCache.gripModelResource);

            ResourceLocation gripTexture = renderCache.gripModel.getTextureResource(animatable, this);
            renderCache.gripRenderType = CheckedResourceLocation.exists(gripTexture)
                    ? RenderType.entityTranslucent(gripTexture)
                    : renderCache.renderType;
        }

        if (renderCache.gripModelExists) {
            BakedGeoModel gripModel = renderCache.gripModel.getBakedModel(renderCache.gripModelResource);
            BakedGeoModel rootModel = getCachedRootModel();
            syncGripToRoot(gripModel, rootModel);

            this.reRender(gripModel, poseStack, bufferSource, animatable, renderCache.gripRenderType,
                    bufferSource.getBuffer(renderCache.gripRenderType), partialTick, packedLight, packedOverlay,
                    this.getRenderColor(animatable, partialTick, packedLight).argbInt());
        }

        if (bladeRenderLayer.getBlades() != renderCache.bladesData)
            bladeRenderLayer.setBlades(renderCache.bladesData);
        syncPartLayer(emitterRenderLayer, renderCache.emitterData);
        syncPartLayer(guardRenderLayer, renderCache.guardData);
        syncPartLayer(pommelRenderLayer, renderCache.pommelData);

        bladeRenderLayer.setShouldRender(!isGui);
        emitterRenderLayer.setGUIRender(isGui);
        guardRenderLayer.setGUIRender(isGui);
        pommelRenderLayer.setGUIRender(isGui);

        if (isGui)
            renderBladeColorIndicator(poseStack, bufferSource, packedLight);

        super.renderByItem(stack, transformType, poseStack, bufferSource, packedLight, packedOverlay);
    }

    private BakedGeoModel getCachedRootModel() {
        if (renderCache.rootModel == null)
            renderCache.rootModel = model.getBakedModel(model.getModelResource(animatable, this));
        return renderCache.rootModel;
    }

    private void syncGripToRoot(BakedGeoModel gripModel, BakedGeoModel rootModel) {
        gripModel.getBone(ANCHOR_ROOT).ifPresent(gripBone ->
                rootModel.getBone("root").ifPresentOrElse(
                        rootBone -> {
                            gripBone.updatePosition(
                                    rootBone.getPosX() - 8,
                                    rootBone.getPosY() + 8,
                                    rootBone.getPosZ() + 8.5f
                            );
                            gripBone.markPositionAsChanged();
                        },
                        () -> Partium.LOG.warn("No root bone found in {}", this.animatable)
                ));

        syncJoint(gripModel, rootModel, "joint_emitter");
        syncJoint(gripModel, rootModel, "joint_guard");
        syncJoint(gripModel, rootModel, "joint_pommel");
    }

    private static void syncJoint(BakedGeoModel source, BakedGeoModel target, String boneName) {
        source.getBone(boneName).ifPresent(from -> target.getBone(boneName).ifPresent(to -> {
            to.setPivotX(from.getPivotX() + JOINT_OFFSET_X);
            to.setPivotY(from.getPivotY() + JOINT_OFFSET_Y);
            to.setPivotZ(from.getPivotZ() + JOINT_OFFSET_Z);

            to.setRotX(from.getRotX());
            to.setRotY(from.getRotY());
            to.setRotZ(from.getRotZ());
        }));
    }

    private static void syncPartLayer(ModelRenderLayer<PartiumSwordItem> layer, ModelPart part) {
        if (shouldRender(part.model(), layer.getResource())) {
            layer.setResource(part.model());
            layer.setScale(part.scale());
            layer.setRetry(true);
        }
    }

    private static boolean shouldRender(ResourceLocation input, ResourceLocation current) {
        return input != null
                && !input.equals(current)
                && !input.equals(Util.EMPTY_RESOURCE_LOCATION);
    }

    private void renderBladeColorIndicator(PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        Map<String, BladePart> blades = renderCache.bladesData;
        if (blades == null || blades.isEmpty()) return;

        BladePart blade = blades.values().iterator().next();
        VertexConsumer buffer = bufferSource.getBuffer(GUI_INDICATOR_RENDER_TYPE);
        Matrix4f matrix = poseStack.last().pose();

        drawTriangle(buffer, matrix, packedLight, blade.plasmaBlade().outerColor(), 0.4f, 0.75f);
        drawTriangle(buffer, matrix, packedLight, blade.plasmaBlade().innerColor(), 0.2f, 0.76f);
    }

    private static void drawTriangle(VertexConsumer buffer, Matrix4f matrix, int packedLight, int color, float size, float z) {
        buffer.addVertex(matrix, -size, -size, z)
                .setColor(color).setUv(0f, 0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0f, 0f, 1f);
        buffer.addVertex(matrix, size, -size, z)
                .setColor(color).setUv(0f, 0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0f, 0f, 1f);
        buffer.addVertex(matrix, 0f, size * 1.5f, z)
                .setColor(color).setUv(0f, 0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0f, 0f, 1f);
    }

    public void pushBladeJointsChecked(GeoBone bladeJoint) {
        bladeRenderLayer.pushBonesChecked(bladeJoint);
    }

    public void setBladeEmitterLocation(Vector3f location) {
        bladeRenderLayer.setEmitterLocation(location);
    }

    public Vector3f getBladeEmitterLocation() {
        return bladeRenderLayer.getEmitterLocation();
    }

    public void setBladeParentScale(float scale) {
        bladeRenderLayer.setParentScale(scale);
    }
}