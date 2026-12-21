package xerca.xercapaint.client;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.util.Mth;
import xerca.xercapaint.CanvasType;

public class EaselModel extends EntityModel<EaselRenderState> {
    private final ModelPart bottomBar;
    private final ModelPart topBar;

    public EaselModel(ModelPart root) {
        super(root);
        this.bottomBar = root.getChild("bottomBar");
        this.topBar = root.getChild("topBar");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition meshDefinition = new MeshDefinition();
        PartDefinition partDefinition = meshDefinition.getRoot();

        partDefinition.addOrReplaceChild("bb_main", CubeListBuilder.create(),
                PartPose.offsetAndRotation(0.0f, 24.0f, 0.0f, 0.0f, 0.0f, 0.0f));

        partDefinition.addOrReplaceChild("cube_r1", CubeListBuilder.create()
                        .texOffs(12, 0).addBox(-5.5f, -31.5f, -0.8f, 1.0f, 26.0f, 1.0f),
                PartPose.offsetAndRotation(5.0f, 24.0f, -5.0f, -0.2618f, 0.0f, 0.0f));

        partDefinition.addOrReplaceChild("bottomBar", CubeListBuilder.create()
                        .texOffs(0, 0).addBox(-4.5f, -0.5f, -0.5f, 9.0f, 1.0f, 1.0f),
                PartPose.offsetAndRotation(0.0f, 16.1f, -4.0f, -0.2618f, 0.0f, 0.0f));

        partDefinition.addOrReplaceChild("topBar", CubeListBuilder.create()
                        .texOffs(2, 2).addBox(-3.0f, -14.0f, -0.5f, 6.0f, 1.0f, 1.0f),
                PartPose.offsetAndRotation(0.0f, 16.75f, -4.0f, -0.2618f, 0.0f, 0.0f));

        partDefinition.addOrReplaceChild("cube_r3", CubeListBuilder.create()
                        .texOffs(8, 0).addBox(-0.5f, -21.0f, -1.0f, 1.0f, 21.0f, 1.0f),
                PartPose.offsetAndRotation(0.0f, 24.0f, 6.0f, 0.2618f, 0.0f, 0.0f));

        partDefinition.addOrReplaceChild("cube_r4", CubeListBuilder.create()
                        .texOffs(4, 0).addBox(0.0f, -29.0f, -1.0f, 1.0f, 29.0f, 1.0f),
                PartPose.offsetAndRotation(5.0f, 24.0f, -5.0f, -0.2618f, 0.0f, -0.1309f));

        partDefinition.addOrReplaceChild("cube_r5", CubeListBuilder.create()
                        .texOffs(0, 0).addBox(-1.0f, -29.0f, -1.0f, 1.0f, 29.0f, 1.0f),
                PartPose.offsetAndRotation(-5.0f, 24.0f, -5.0f, -0.2618f, 0.0f, 0.1309f));

        return LayerDefinition.create(meshDefinition, 16, 32);
    }

    @Override
    public void setupAnim(EaselRenderState state) {
        CanvasType canvasType = state.canvasType;
        if (canvasType != null && canvasType != CanvasType.SMALL) {
            float squareness = squareness(canvasType);
            bottomBar.y = Mth.lerp(squareness, 13.5f, 16.6f);
            bottomBar.z = Mth.lerp(squareness, -3.25f, -4.0f);
            topBar.y = Mth.lerp(squareness, 16.25f, 9.8f);
            topBar.z = Mth.lerp(squareness, -4.0f, -2.25f);
            return;
        }

        // Default values
        bottomBar.y = 16.1f;
        bottomBar.z = -4.0f;
        topBar.y = 16.75f;
        topBar.z = -4.0f;
    }

    /**
     * Blends multi-block easel layouts from a canvas twice as wide as tall (0) to a square or portrait one (1).
     */
    static float squareness(CanvasType canvasType) {
        float ratio = (float) CanvasType.getHeight(canvasType) / CanvasType.getWidth(canvasType);
        return Math.clamp(ratio * 2 - 1, 0f, 1f);
    }
}
