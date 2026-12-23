package de.abq.partium.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.DefaultedItemGeoModel;
import software.bernie.geckolib.renderer.GeoItemRenderer;

import java.io.Console;
import java.util.Map;
import java.util.Optional;

public class SwordRenderer extends GeoItemRenderer<PartiumSwordItem> {
    static class RenderCache{
        public static ResourceLocation renderTexLocation;
        public static RenderType renderType;


        public static PartsComponents partsComponents;
        public static Map<String, BladePart> bladesData;

        public static DynamicItemModel<PartiumSwordItem> dynGripModel;
        public static ResourceLocation gripModelResource;

        public static ModelPart emitterData;
        public static ModelPart guardData;
        public static ModelPart gripData;
        public static ModelPart pommelData;

    }
    public static boolean isReloading = false;

    private final BladeRenderLayer bladeRenderLayer = new BladeRenderLayer(this);
    private final ModelRenderLayer<PartiumSwordItem> emitterRenderLayer = new ModelRenderLayer<>(this, "emitter");
    private final ModelRenderLayer<PartiumSwordItem> pommelRenderLayer = new ModelRenderLayer<>(this, "pommel");
    private final ModelRenderLayer<PartiumSwordItem> guardRenderLayer = new ModelRenderLayer<>(this, "guard");

    public static final String ANCHOR_ROOT = "bb_main";

    private BakedGeoModel gripModel = null;

    private boolean isGUIRendered = false;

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


            RenderCache.partsComponents = null;
            RenderCache.renderTexLocation = null;

            RenderCache.dynGripModel = null;
            RenderCache.bladesData = null;
            RenderCache.gripModelResource = null;
            RenderCache.renderType = null;

            return;
        }
        this.animatable = (PartiumSwordItem) stack.getItem();
        this.currentItemStack = stack;
        this.renderPerspective = transformType;
        float partialTick = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);

        if (RenderCache.renderTexLocation != getTextureLocation(animatable)) {
            RenderCache.renderTexLocation = getTextureLocation(animatable);
            RenderCache.renderType = getRenderType(animatable, getTextureLocation(animatable), bufferSource, partialTick);
        }
        if (RenderCache.renderType == null) {
            Partium.LOG.warn("renderType == null");
            return;
        }

        PartsComponents parts = stack.getComponents().get(PartiumDataComponents.SWORD_PARTS);
        if (RenderCache.partsComponents != parts) {
            RenderCache.partsComponents = parts;

            if (parts == null) {
                Partium.LOG.warn("parts == null");
                return;
            }

            RenderCache.bladesData = BladePart.into(RenderCache.partsComponents.blades());

            RenderCache.emitterData = RenderCache.partsComponents.emitter();
            RenderCache.guardData = RenderCache.partsComponents.guard();
            RenderCache.gripData = RenderCache.partsComponents.grip();
            RenderCache.pommelData = RenderCache.partsComponents.pommel();
        }

        if (RenderCache.dynGripModel == null) {
            RenderCache.dynGripModel = new DynamicItemModel<>(RenderCache.gripData.model());
            RenderCache.gripModelResource = RenderCache.dynGripModel.getModelResource(animatable);
        } else {
            RenderCache.dynGripModel.setResourceLocation(RenderCache.gripData.model());
        }
        var gripModelResource = RenderCache.gripModelResource;
        boolean gripModelExists = CheckedResourceLocation.exists(gripModelResource);
        if ( gripModelExists ) {
            this.gripModel = RenderCache.dynGripModel.getBakedModel(gripModelResource);
            BakedGeoModel rootModel = model.getBakedModel(this.model.getModelResource((PartiumSwordItem) stack.getItem())); //TODO: also cache, need to understand first. Is this resource location == to
            this.gripModel.getBone(ANCHOR_ROOT).ifPresent(gripBone -> {
                Optional<GeoBone> rootBone = rootModel.getBone("root");
                if (rootBone.isEmpty()) {
                    Partium.LOG.warn("No root bone found in {}", this.animatable);
                    return;
                }

                gripBone.updatePosition(
                        rootBone.get().getPosX()-8,
                        rootBone.get().getPosY()+8,
                        rootBone.get().getPosZ()+8.5f
                );
                gripBone.markPositionAsChanged();
            });

            this.gripModel.getBone("joint_emitter").ifPresent(emitterJoint -> {
                rootModel.getBone("joint_emitter").ifPresent(joint -> {
                    joint.setPivotX(emitterJoint.getPivotX() + .13f);
                    joint.setPivotY(emitterJoint.getPivotY() - .13f);
                    joint.setPivotZ(emitterJoint.getPivotZ() + .5f);

                    joint.setRotX(emitterJoint.getRotX());
                    joint.setRotY(emitterJoint.getRotY());
                    joint.setRotZ(emitterJoint.getRotZ());
                });
            });

            this.gripModel.getBone("joint_guard").ifPresent(guardJoint -> {
                rootModel.getBone("joint_guard").ifPresent(joint -> {
                    joint.setPivotX(guardJoint.getPivotX() + .13f);
                    joint.setPivotY(guardJoint.getPivotY() - .13f);
                    joint.setPivotZ(guardJoint.getPivotZ() + .5f);

                    joint.setRotX(guardJoint.getRotX());
                    joint.setRotY(guardJoint.getRotY());
                    joint.setRotZ(guardJoint.getRotZ());
                });
            });

            this.gripModel.getBone("joint_pommel").ifPresent(pommelJoint -> {
                rootModel.getBone("joint_pommel").ifPresent(joint -> {
                    joint.setPivotX(pommelJoint.getPivotX() + .13f);
                    joint.setPivotY(pommelJoint.getPivotY() - .13f);
                    joint.setPivotZ(pommelJoint.getPivotZ() + .5f);

                    joint.setRotX(pommelJoint.getRotX());
                    joint.setRotY(pommelJoint.getRotY());
                    joint.setRotZ(pommelJoint.getRotZ());
                });
            });
        }

        //TODO: convert to simple class
        if (this.bladeRenderLayer.getBlades() != RenderCache.bladesData) {
            this.bladeRenderLayer.setBlades(RenderCache.bladesData);
        }
        if (shouldRender(RenderCache.emitterData.model(), this.emitterRenderLayer.getResource())) {
            this.emitterRenderLayer.setResource(RenderCache.emitterData.model());
            this.emitterRenderLayer.setScale(RenderCache.emitterData.scale());
            this.emitterRenderLayer.setRetry(true);
        }
        if (shouldRender(RenderCache.guardData.model(), this.guardRenderLayer.getResource())) {
            this.guardRenderLayer.setResource(RenderCache.guardData.model());
            this.guardRenderLayer.setScale(RenderCache.guardData.scale());
            this.guardRenderLayer.setRetry(true);
        }
        if (shouldRender(RenderCache.pommelData.model(), this.pommelRenderLayer.getResource())) {
            this.pommelRenderLayer.setResource(RenderCache.pommelData.model());
            this.pommelRenderLayer.setScale(RenderCache.pommelData.scale());
            this.pommelRenderLayer.setRetry(true);
        }

        if ( gripModelExists ){
            if (CheckedResourceLocation.exists(RenderCache.dynGripModel.getTextureResource(animatable))) RenderCache.renderType = RenderType.entityTranslucent(RenderCache.dynGripModel.getTextureResource(animatable));
            this.reRender(this.gripModel, poseStack, bufferSource, animatable, RenderCache.renderType, bufferSource.getBuffer(RenderCache.renderType), partialTick, packedLight, packedOverlay, this.getRenderColor(animatable, partialTick, packedLight).argbInt());
        }

        this.bladeRenderLayer.setShouldRender(renderPerspective != ItemDisplayContext.GUI);
        this.emitterRenderLayer.setGUIRender(renderPerspective == ItemDisplayContext.GUI);
        this.guardRenderLayer.setGUIRender(renderPerspective == ItemDisplayContext.GUI);
        this.pommelRenderLayer.setGUIRender(renderPerspective == ItemDisplayContext.GUI);

        /*
        if (renderPerspective == ItemDisplayContext.GUI){
            //TODO: FIX!!!!!! (Make a triangle to indicate the inner and outer color )
           bufferSource.getBuffer(renderType).addVertex(-1,-1,-1).setLight(0xF000F0).setColor(this.bladeRenderLayer.getPrimaryOuterColor()).setOverlay(OverlayTexture.NO_OVERLAY).setNormal(1,1,1).setUv(0,0);
           bufferSource.getBuffer(renderType).addVertex(0f,0f,0).setLight(0xF000F0).setColor(this.bladeRenderLayer.getPrimaryOuterColor()).setOverlay(OverlayTexture.NO_OVERLAY).setNormal(1,1,1).setUv(0,0);
           bufferSource.getBuffer(renderType).addVertex(1f,1f,1).setLight(0xF000F0).setColor(this.bladeRenderLayer.getPrimaryOuterColor()).setOverlay(OverlayTexture.NO_OVERLAY).setNormal(1,1,1).setUv(0,0);
           // //bufferSource.getBuffer(renderType).addVertex(matrix, 0.5f,0,0).setLight(0xF000F0).setColor(this.bladeRenderLayer.getPrimaryInnerColor()).setOverlay(packedOverlay).setNormal(1,1,1).setUv(0,0);
            //bufferSource.getBuffer(renderType).addVertex(matrix, 0,1,0).setLight(0xF000F0).setColor(this.bladeRenderLayer.getPrimaryInnerColor()).setOverlay(packedOverlay).setNormal(1,1,1).setUv(0,0);
            //bufferSource.getBuffer(renderType).addVertex(matrix, 1,1,0).setLight(0xF000F0).setColor(this.bladeRenderLayer.getPrimaryInnerColor()).setOverlay(packedOverlay).setNormal(1,1,1).setUv(0,0);
        }*/
        super.renderByItem(stack, transformType, poseStack, bufferSource, packedLight, packedOverlay);
    }

    private boolean shouldRender(ResourceLocation input, ResourceLocation compare){
        return (
                (input != compare) &&
                (input != Util.EMPTY_RESOURCE_LOCATION)
        );
    }

    public void pushBladeJointsChecked(GeoBone bladeJoint) {
        bladeRenderLayer.pushBonesChecked(bladeJoint);
    }
    public void setBladeEmitterLocation(Vector3f location){
        bladeRenderLayer.setEmitterLocation(location);
    }
    public Vector3f getBladeEmitterLocation(){
        return bladeRenderLayer.getEmitterLocation();
    }
    public void setBladeParentScale(float scale){
        bladeRenderLayer.setParentScale(scale);
    }
}
