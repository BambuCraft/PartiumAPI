package de.abq.partium.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import de.abq.partium.Partium;
import de.abq.partium.client.model.DynamicItemModel;
import de.abq.partium.common.data_components.parts.BladePart;
import de.abq.partium.common.item.PartiumSwordItem;
import de.abq.partium.util.CheckedResourceLocation;
import de.abq.partium.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Tuple;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.util.Color;

import java.util.*;

public class BladeRenderLayer extends ModelRenderLayer<PartiumSwordItem>{
    private Map<String, BladePart> blades = null;
    private List<GeoBone> bones = new ArrayList<>();
    private final Vector3f emitterLocation;
    private boolean shouldRender = true;

    private int primaryInnerColor = -1;
    private int primaryOuterColor = -1;

    private static final ResourceLocation MINECRAFT_EMPTY_RESOURCE = ResourceLocation.fromNamespaceAndPath("minecraft", "");

    /** Caches the resolved model data per blade part resource; see {@link #resolveBladeModel}. */
    private final Map<ResourceLocation, ResolvedBladeModel> resolvedBladeModels = new HashMap<>();
    private final Vector3f scratchTranslate = new Vector3f();
    private final Quaternionf scratchRotation = new Quaternionf();

    public BladeRenderLayer(SwordRenderer entityRendererIn) {
        super(entityRendererIn);
        this.emitterLocation = new Vector3f();
    }

    @Override
    public void renderForBone(PoseStack poseStack, PartiumSwordItem animatable, GeoBone bone, RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer, float partialTick, int packedLight, int packedOverlay) {
        if (!shouldRender || blades == null) return;
        for ( GeoBone blade_joint : this.bones ){

            // The blade data (including the colors converted to ARGB ints) is built once per
            // slot/parts change in SwordRenderer and only looked up here by bone name,
            // so nothing is recreated per frame.
            BladePart bladeData = BladePart.getByString(blades, blade_joint.getName());
            if (bladeData == null) continue;

            //TODO: Render both if model is not empty
            if (bladeData.model() == null || bladeData.model().getPath().isBlank() || bladeData.model().getNamespace().isBlank()){
                primaryInnerColor = bladeData.plasmaBlade().innerColor();
                primaryOuterColor = bladeData.plasmaBlade().outerColor();
                boolean isBladeFineCut = bladeData.plasmaBlade().fineCut();
                boolean isBladeCracked = bladeData.plasmaBlade().cracked(); //TODO: Not handled yet (prob, tessellation)

                Tuple<MultiBufferSource, PoseStack> blade = LightsaberBladeRenderHelper.render(
                        bufferSource, poseStack, blade_joint, bladeData.plasmaBlade().length() * 2,
                        primaryInnerColor, this.emitterLocation, this.parentScale, isBladeFineCut, isBladeCracked
                );

                bufferSource = blade.getA();
                poseStack = blade.getB();
            } else {
                setScale(bladeData.scale());
                setResource(bladeData.model());
                setRetryWholeDraw(true);
                renderModel(poseStack, animatable, blade_joint, renderType, bufferSource, buffer, partialTick, packedLight, packedOverlay);
            }
        }
        this.bones.clear();
        super.renderForBone(poseStack, animatable, bone, renderType, bufferSource, buffer, partialTick, packedLight, packedOverlay);
    }

    @Override
    public void renderModel(PoseStack poseStack, PartiumSwordItem animatable, GeoBone bone, RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer, float partialTick, int packedLight, int packedOverlay) {
        if (!retryWholeDraw || resource == null || resource.equals(Util.EMPTY_RESOURCE_LOCATION) || resource.equals(MINECRAFT_EMPTY_RESOURCE)) return;
        if (bone.getParent() == null || !bone.getParent().getName().equals("joint_blade")) return;

        ResolvedBladeModel resolved = resolveBladeModel(animatable);
        if (resolved == null) return;

        Vector3f translate = scratchTranslate.set(((SwordRenderer) this.getRenderer()).getBladeEmitterLocation());
        translate.add(bone.getPivotX(), bone.getPivotY(), bone.getPivotZ());

        poseStack.pushPose();
        poseStack.translate(
                translate.x / 16.0,
                translate.y / 16.0,
                translate.z / 16.0
        );

        poseStack.scale(scale, scale, scale);
        poseStack.rotateAround(scratchRotation.rotationXYZ(bone.getRotX(), bone.getRotY(), bone.getRotZ()), bone.getPivotX(), bone.getPivotY(), bone.getPivotZ());

        if (resolved.renderType != null)
            renderType = resolved.renderType;

        BakedGeoModel bakedGeoModel = resolved.dynModel.getBakedModel(resolved.modelResource);
        this.getRenderer().reRender(bakedGeoModel, poseStack, bufferSource, animatable, renderType, bufferSource.getBuffer(renderType), partialTick, packedLight, packedOverlay, Color.WHITE.argbInt());
        poseStack.popPose();
    }

    /**
     * Resolves the dynamic model, its baked resource location and render type for the current
     * blade part resource and caches the result in {@link #resolvedBladeModels}, so the resource
     * manager lookups and the {@link RenderType} allocation only happen once per part instead of
     * every frame. A cache entry is dropped whenever the {@link Partium#known_models} entry
     * changes identity, which covers resource reloads (the map is cleared then) and missing
     * parts (the map stores a null placeholder then).
     */
    private ResolvedBladeModel resolveBladeModel(PartiumSwordItem animatable) {
        if (!Partium.known_models.containsKey(resource))
            Partium.known_models.put(resource, new DynamicItemModel<>(resource));

        DynamicItemModel<PartiumSwordItem> dynModel = (DynamicItemModel<PartiumSwordItem>) Partium.known_models.get(resource);
        if (dynModel == null) return null;

        ResolvedBladeModel resolved = resolvedBladeModels.get(resource);
        if (resolved != null && resolved.dynModel == dynModel) {
            if (!resolved.modelExists) return null;
            return resolved;
        }

        resolved = new ResolvedBladeModel();
        resolved.dynModel = dynModel;
        resolved.modelResource = dynModel.getModelResource(animatable);
        resolved.modelExists = CheckedResourceLocation.exists(resolved.modelResource);

        if (resolved.modelExists) {
            ResourceLocation textureResource = dynModel.getTextureResource(animatable);
            if (CheckedResourceLocation.exists(textureResource))
                resolved.renderType = RenderType.entityTranslucent(textureResource);
        } else {
            //TODO: make configurable
            LocalPlayer player = Minecraft.getInstance().player;
            if (player != null)
                player.sendSystemMessage(Component.literal("[WARNING] "+ resolved.modelResource + " is not available, you mite need the correct resourcepack to use this part"));
            Partium.known_models.replace(resource, null);
        }

        resolvedBladeModels.put(resource, resolved);
        return resolved.modelExists ? resolved : null;
    }

    /** Cached per-blade-part model data, see {@link #resolveBladeModel}. */
    private static final class ResolvedBladeModel {
        private DynamicItemModel<PartiumSwordItem> dynModel;
        private ResourceLocation modelResource;
        private boolean modelExists;
        private RenderType renderType;
    }

    public Map<String, BladePart> getBlades() {
        return blades;
    }
    public void setBlades(Map<String, BladePart> blades) {
        this.blades = blades;
    }

    public Vector3f getEmitterLocation() {
        return emitterLocation;
    }
    public void setEmitterLocation(Vector3f emitterLocation) {
        this.emitterLocation.set(emitterLocation);
    }

    public List<GeoBone> getBones() {
        return bones;
    }
    public void setBones(List<GeoBone> bones) {
        this.bones = bones;
    }
    public void pushBones(List<GeoBone> bones){
        this.bones.addAll(bones);
    }
    public void pushBones(GeoBone bone){
        this.bones.add(bone);
    }
    public void pushBonesChecked(List<GeoBone> bones){
        if (!this.bones.containsAll(bones)) pushBones(bones);
    }
    public void pushBonesChecked(GeoBone bone){
        if (!this.bones.contains(bone)) pushBones(bone);
    }

    public void setShouldRender(boolean shouldRender) {
        this.shouldRender = shouldRender;
    }

    public int getPrimaryInnerColor(){
        return this.primaryInnerColor;
    }
    public int getPrimaryOuterColor(){
        return this.primaryOuterColor;
    }
}
