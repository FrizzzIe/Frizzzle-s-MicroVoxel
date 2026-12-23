#version 330 core
uniform samplerBuffer Paths;
uniform mat4 View;
uniform mat4 Projection;
uniform vec3 Origin;
uniform float Age;
uniform vec4 Sprite;
out vec2 uv;
out float shade;

// One shared cube, expanded by the GPU for every instance. No per-frame CPU stone transforms.
const vec3 corners[8] = vec3[8](vec3(-1,-1,-1),vec3(1,-1,-1),vec3(1,1,-1),vec3(-1,1,-1),
                              vec3(-1,-1,1),vec3(1,-1,1),vec3(1,1,1),vec3(-1,1,1));
const int indices[36] = int[36](0,2,1,0,3,2, 4,5,6,4,6,7, 0,4,7,0,7,3,
                               1,2,6,1,6,5, 0,1,5,0,5,4, 3,7,6,3,6,2);
const vec2 coords[6] = vec2[6](vec2(0,0),vec2(1,1),vec2(1,0),vec2(0,0),vec2(0,1),vec2(1,1));
mat3 turn(vec3 a) {
    vec3 c=cos(a), s=sin(a);
    return mat3(c.z,-s.z,0,s.z,c.z,0,0,0,1) * mat3(c.y,0,s.y,0,1,0,-s.y,0,c.y)
         * mat3(1,0,0,0,c.x,-s.x,0,s.x,c.x);
}
void main() {
    vec4 header=texelFetch(Paths,gl_InstanceID*2);
    vec4 spin=texelFetch(Paths,gl_InstanceID*2+1);
    int offset=int(header.x), count=int(header.y);
    float t=max(0.0,Age);
    int lo=0, hi=count-1;
    // At most 256 sparse keyframes; binary search is independent of frame rate.
    for(int i=0;i<8;i++) {
        if(hi-lo<=1) break;
        int mid=(lo+hi)/2;
        if(texelFetch(Paths,offset+mid).w<=t) lo=mid; else hi=mid;
    }
    vec4 a=texelFetch(Paths,offset+lo), b=texelFetch(Paths,offset+hi);
    vec3 center=mix(a.xyz,b.xyz,clamp((t-a.w)/max(0.00001,b.w-a.w),0.0,1.0));
    vec3 angles=spin.xyz*max(0.0,t-header.z);
    vec3 restingStart=spin.xyz*max(0.0,header.w-header.z-0.15);
    vec3 restingAngle=round(restingStart/1.570796327)*1.570796327;
    if(t>header.w-0.15) angles=mix(restingStart,restingAngle,smoothstep(header.w-0.15,header.w,t));
    mat3 rotation=turn(angles);
    vec3 vertex=rotation*(corners[indices[gl_VertexID]]*0.125);
    gl_Position=Projection*View*vec4(Origin+center+vertex,1.0);
    if(t>header.w+0.2) gl_Position=vec4(2,2,2,1);
    vec2 tile=vec2(float(gl_InstanceID%4),float((gl_InstanceID/4)%4))*0.25;
    uv=mix(Sprite.xy,Sprite.zw,tile+coords[gl_VertexID%6]*0.25);
    int face=gl_VertexID/6;
    vec3 normal=rotation*(face==0?vec3(0,0,-1):face==1?vec3(0,0,1):face==2?vec3(-1,0,0):
                         face==3?vec3(1,0,0):face==4?vec3(0,-1,0):vec3(0,1,0));
    shade=(0.65+0.35*max(0.0,dot(normal,normalize(vec3(0.2,1,0.4)))))*spin.w;
}
