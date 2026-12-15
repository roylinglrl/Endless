package dev.endless.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.ARGB;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** A camera-facing four-point star carried by a world-space, distance-limited wake. */
final class StarMissile {
    private static final float LENGTH = 2.2f;
    private static final int SEGMENTS = 24;
    private static final float[] X = {1,1,0,-1,-1,-1,0,1};
    private static final float[] Y = {0,1,1,1,0,-1,-1,-1};

    static void submit(SpellFlightRenderer.State shot, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        // Transform the path into the billboard basis before queuing the draw. The camera can
        // change after submission, but the trail must remain attached to this frame's star.
        var direction = camera.orientation.transformInverse(shot.forward.toVector3f());
        var offset = camera.orientation.transformInverse(shot.right.scale(.43*shot.hand).add(shot.up.scale(-.24)).toVector3f());
        pose.pushPose();
        pose.rotate(camera.orientation);
        collector.submitCustomGeometry(pose, RenderTypes.debugQuads(), (matrix, vertices) ->
                new StarMissile(matrix.pose(), vertices, direction, offset, shot.distance, shot.ageInTicks).draw());
        pose.popPose();
    }

    private final Matrix4fc matrix;
    private final VertexConsumer vertices;
    private final Vector3f forward, offset;
    private final float distance, age, nx, ny, headFade;
    private final Vector3f center = new Vector3f();

    private StarMissile(Matrix4fc matrix, VertexConsumer vertices, Vector3f forward, Vector3f offset, float distance, float age) {
        this.matrix = matrix;
        this.vertices = vertices;
        this.forward = forward;
        this.offset = offset;
        this.distance = distance;
        this.age = age;
        // Screen-space normal to the flight including convergence from the casting hand.
        float slope = Math.max(0, 1-(distance-LENGTH*.5f)/6)/3;
        float dx = forward.x-offset.x*slope, dy = forward.y-offset.y*slope;
        float speed = (float)Math.hypot(dx,dy);
        // Looking down the path foreshortens the wake. Fade its overlapping portion
        // rather than drawing close translucent quads across the white center.
        headFade = .14f / Math.max(.08f, speed);
        nx = speed < .015f ? 0 : -dy/speed;
        ny = speed < .015f ? 1 : dx/speed;
    }

    private void at(float back) {
        float near = Math.max(0,1-(distance-back)/6);
        center.set(forward).mul(-back).fma(near*near,offset);
    }

    private void vertex(float x, float y, int color) {
        vertices.addVertex(matrix,center.x+x,center.y+y,center.z).setColor(color);
    }

    private void draw() {
        float length = Math.min(LENGTH,distance-.32f);
        ribbon(length, .078f, .08f, 0x7d485bff, 0x005b20ef);
        ribbon(length, .043f, -.62f, 0xe87864ff, 0x00662cda);
        ribbon(length, .031f, .62f, 0xef47ccff, 0x009943ff);
        ribbon(length, .013f, .08f, 0xffe1ffff, 0x008f70ff);
        stardust(length);

        at(0);
        float radius = .19f * nearScale(0) * (1 + .055f*(float)Math.sin(age*.65f));
        // The violet fringe, cyan inner rays and white core share edges, avoiding z-fighting.
        ring(radius, 0, 0, 0xffffffff, .50f, .13f, 0xffedffff);
        ring(radius, .50f, .13f, 0xffedffff, .76f, .23f, 0xff58dcff);
        ring(radius, .76f, .23f, 0xff58dcff, 1f, .31f, 0xea5443ff);
        ring(radius, 1f, .31f, 0xea5443ff, 1.34f, .64f, 0x007437ef);
    }

    private void ring(float radius, float inner, float cornerIn, int c1, float outer, float cornerOut, int c2) {
        for (int i=0;i<8;i++) {
            int j=(i+1)%8;
            float a=radius*((i&1)==0 ? inner : cornerIn);
            float b=radius*((i&1)==0 ? cornerIn : inner);
            float c=radius*((i&1)==0 ? outer : cornerOut);
            float d=radius*((i&1)==0 ? cornerOut : outer);
            vertex(X[i]*a,Y[i]*a,c1);
            vertex(X[j]*b,Y[j]*b,c1);
            vertex(X[j]*d,Y[j]*d,c2);
            vertex(X[i]*c,Y[i]*c,c2);
        }
    }

    private float nearScale(float back) {
        return Math.clamp((distance-back)*.65f,.18f,1f);
    }

    private void ribbon(float length, float width, float phase, int head, int tail) {
        float x=0, y=0, z=0, previousWidth=0;
        int previousColor=head;
        for (int i=0;i<=SEGMENTS;i++) {
            float t = i/(float)SEGMENTS;
            float back = length*t;
            float scale = nearScale(back);
            float wave = .085f * Math.min(1, back*2.6f) * (float)Math.sin(back*4.1f-age*.27f+phase) * scale;
            at(back);
            center.add(nx*wave,ny*wave,0);
            float w = width*(1-t*t)*scale;
            int tint = ARGB.srgbLerp(t*t,head,tail);
            float opacity = Math.min(1,back/headFade);
            int color = (tint & 0xffffff) | (Math.round((tint >>> 24)*opacity) << 24);
            if (i>0) {
                vertices.addVertex(matrix,x-nx*previousWidth,y-ny*previousWidth,z).setColor(previousColor);
                vertices.addVertex(matrix,x+nx*previousWidth,y+ny*previousWidth,z).setColor(previousColor);
                vertex(nx*w,ny*w,color);
                vertex(-nx*w,-ny*w,color);
            }
            x=center.x; y=center.y; z=center.z;
            previousColor=color;
            previousWidth=w;
        }
    }

    private void stardust(float length) {
        for (int i=0;i<5;i++) {
            float t=(i*.2f+age*.075f)%1;
            float back=(.25f+.75f*t)*LENGTH;
            if (back>length) continue;
            at(back);
            float scale=nearScale(back);
            float drift=(i%2==0 ? 1 : -1)*(.10f+.12f*t)*scale;
            center.add(nx*drift,ny*drift,0);
            float size=(.019f+.013f*(i%3))*(float)Math.sin(t*Math.PI)*scale;
            ring(size,0,0,0xffffffff,1,.23f,0xcaac8cff);
        }
    }
}
