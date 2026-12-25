#version 430 core

layout(location = 0) in uint a_PosAndSection;
layout(location = 1) in uint a_BrickAndFace;

layout(std430, binding = 0) readonly buffer BrickBuffer {
    uint u_Bricks[];
};

uniform mat4 u_ProjectionMatrix;
uniform mat4 u_ModelViewMatrix;
uniform vec3 u_RegionOffset;

out vec3 v_CamRelPos;
flat out vec3 v_BlockOriginCamRel;
flat out uint v_BrickOffset;
flat out uint v_HullFace;

uvec3 decodeSectionCoord(uint sectionIdx) {
    // Matches Sodium's LocalSectionIndex: X in bits 5..7, Y in bits 0..1, Z in bits 2..4
    return (uvec3(sectionIdx) >> uvec3(5u, 0u, 2u)) & uvec3(7u, 3u, 7u);
}

void main() {
    uint secX8 = a_PosAndSection & 0xFFu;
    uint secY8 = (a_PosAndSection >> 8u) & 0xFFu;
    uint secZ8 = (a_PosAndSection >> 16u) & 0xFFu;
    uint sectionIdx = (a_PosAndSection >> 24u) & 0xFFu;

    uint brickOffset = a_BrickAndFace & 0x00FFFFFFu;
    uint hullFace = (a_BrickAndFace >> 24u) & 0x7u;

    if (int(brickOffset) >= u_Bricks.length()) {
        v_CamRelPos = vec3(0.0, 0.0, -1.0);
        v_BlockOriginCamRel = vec3(0.0);
        v_BrickOffset = 0u;
        v_HullFace = 0u;
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    uint header0 = u_Bricks[brickOffset];
    vec3 blockInSection = vec3(
        float(header0 & 0xFu),
        float((header0 >> 4u) & 0xFu),
        float((header0 >> 8u) & 0xFu)
    );

    vec3 sectionOrigin = vec3(decodeSectionCoord(sectionIdx)) * 16.0;
    vec3 localPos = vec3(float(secX8), float(secY8), float(secZ8)) * 0.125;

    vec3 camRelPos = u_RegionOffset + sectionOrigin + localPos;
    v_CamRelPos = camRelPos;
    v_BlockOriginCamRel = u_RegionOffset + sectionOrigin + blockInSection;
    v_BrickOffset = brickOffset;
    v_HullFace = hullFace;

    gl_Position = u_ProjectionMatrix * u_ModelViewMatrix * vec4(camRelPos, 1.0);
}
