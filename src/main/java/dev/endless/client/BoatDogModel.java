package dev.endless.client;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.*;

final class BoatDogModel extends EntityModel<BoatDogRenderer.State> {
    private final ModelPart hull=root().getChild("hull");
    private final ModelPart head=hull.getChild("head");
    private final ModelPart jaw=head.getChild("jaw");
    private final ModelPart tuft=head.getChild("tuft");
    BoatDogModel() { super(layer().bakeRoot()); }

    // Each 64x32 UV swatch is one hand-selected material.
    private static CubeListBuilder add(CubeListBuilder b,int color,float x,float y,float z,float w,float h,float d) {
        return b.texOffs(color%2*64,color/2*32).addBox(x,y,z,w,h,d);
    }
    private static LayerDefinition layer() {
        var mesh=new MeshDefinition();
        var body=CubeListBuilder.create();
        add(body,0,-5,0,-8,10,4,16);
        add(body,1,-6,-2,-10,12,3,20);
        add(body,2,-5,-2.5f,-7,10,1,14);
        add(body,0,-5,-4,8,10,3,3);
        add(body,1,-4,-6,10,8,3,3);
        for(int side:new int[]{-1,1}) add(body,0,side>0?5:-7,-4,-9,2,4,19);
        var hull=mesh.getRoot().addOrReplaceChild("hull",body,PartPose.offset(0,16,0));
        var face=CubeListBuilder.create();
        add(face,1,-5,-6,-5,10,7,8);
        add(face,3,-4,-2,-9,8,3,5);
        add(face,2,-2,-3,-10,4,2,2);
        add(face,4,-5,-7,-5,10,2,8);
        add(face,4,-1,-6,-6,3,3,2);
        for(int s:new int[]{-1,1}) {
            add(face,0,s*5-1,-5,-2,2,7,4);
            add(face,5,s*3-1.5f,-5,-6,3,3,2);
            add(face,2,s*3-.5f,-4,-6.5f,1,2,1);
            add(face,4,s*4-1,-7,-6,2,3,3);
        }
        for(int i=-3;i<=3;i+=2) add(face,5,i-.5f,1,-8.7f,1,i<0?2:1,1);
        var head=hull.addOrReplaceChild("head",face,PartPose.offset(0,-3,-7));
        var jaw=CubeListBuilder.create();
        add(jaw,6,-3.5f,1,-7,7,2,8);
        add(jaw,3,-3.5f,2,-7,7,2,8);
        add(jaw,6,0,1,-8,2,1,5);
        add(jaw,7,2,1,-7.5f,.7f,4,.7f);
        head.addOrReplaceChild("jaw",jaw,PartPose.offset(0,1,-2));
        var hair=CubeListBuilder.create();
        add(hair,4,-1,-4,-1,2,4,2);
        add(hair,4,0,-5,-1,3,2,2);
        head.addOrReplaceChild("tuft",hair,PartPose.offset(0,-7,-1));
        for(int i=0;i<4;i++) {
            var leg=CubeListBuilder.create();
            add(leg,0,-1.5f,0,-1.5f,3,5,3);
            add(leg,3,-1.5f,4,-2.5f,3,2,4);
            hull.addOrReplaceChild("paw"+i,leg,PartPose.offset(i%2==0?-4:4,2,i<2?-5:5));
        }
        hull.addOrReplaceChild("tail",add(CubeListBuilder.create(),1,-1,-6,-1,2,7,2),PartPose.offset(0,-5,11));
        return LayerDefinition.create(mesh,128,128);
    }
    @Override public void setupAnim(BoatDogRenderer.State s) {
        super.setupAnim(s);
        float t=s.ageInTicks+s.phase;
        float bite=(float)Math.sin(s.swing*Math.PI);
        float stride=(float)Math.sin(s.walkAnimationPos*1.25f)*Math.min(1,s.walkAnimationSpeed*2);
        hull.y+=.16f*(float)Math.sin(t*.17f)-Math.abs(stride)*.48f;
        hull.zRot=.08f*stride;
        head.yRot=s.yRot*.012f;
        head.xRot=s.xRot*.012f-.18f*bite;
        head.z-=2.4f*bite;
        jaw.xRot=.12f+.61f*bite+.06f*(float)Math.sin(t*.33f);
        tuft.zRot=-.23f+.19f*(float)Math.sin(t*.34f)+bite*.34f;
        hull.getChild("tail").zRot=.46f*(float)Math.sin(t*.41f);
        for(int i=0;i<4;i++) hull.getChild("paw"+i).xRot=(i==0 || i==3?1:-1)*stride*.8f;
    }
}
