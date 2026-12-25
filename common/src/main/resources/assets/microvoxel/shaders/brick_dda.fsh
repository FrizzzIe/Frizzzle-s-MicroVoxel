#version 430 core

#ifdef MICROVOXEL_CONSERVATIVE_DEPTH
layout(depth_greater) out float gl_FragDepth;
#endif

// Per-region brick SSBO (flat uint32 words matching BrickSectionData layout)
layout(std430, binding = 0) readonly buffer BrickBuffer {
    uint u_Bricks[];
};

// Global material face UV/flags palette (6 faces per materialId, indexed by Minecraft Direction.get3DDataValue())
struct MaterialFace {
    vec4 uBasis;      // u = dot(uBasis, vec4(hitLocal, 1.0))
    vec4 vBasis;      // v = dot(vBasis, vec4(hitLocal, 1.0))
    vec4 uvClamp;     // (uMin, vMin, uMax, vMax) inset by half-texel
    uvec4 meta;       // x = tintEnabled (0/1), y = shadeEnabled (0/1), z = reserved, w = reserved
};

layout(std430, binding = 1) readonly buffer MaterialPalette {
    MaterialFace u_Materials[];
};

uniform mat4 u_ProjectionMatrix;
uniform mat4 u_ModelViewMatrix;

uniform sampler2D u_BlockTex;
uniform sampler2D u_LightTex;

uniform float u_DirShade[6]; // Indexed by Minecraft Direction.get3DDataValue(): D, U, N, S, W, E
uniform int u_ZeroToOneDepth;

uniform int u_FogEnabled;
uniform int u_FogShape;
uniform vec4 u_FogColor;
uniform float u_FogStart;
uniform float u_FogEnd;

in vec3 v_CamRelPos;
flat in vec3 v_BlockOriginCamRel;
flat in uint v_BrickOffset;
flat in uint v_HullFace;

out vec4 fragColor;

// Maps BrickGeometry face (0=-X, 1=+X, 2=-Y, 3=+Y, 4=-Z, 5=+Z) to Minecraft Direction.get3DDataValue() (D,U,N,S,W,E)
const uint FACE_TO_DIR3D[6] = uint[6](4u, 5u, 0u, 1u, 2u, 3u);

const vec3 FACE_NORMALS[6] = vec3[6](
    vec3(-1.0, 0.0, 0.0),
    vec3( 1.0, 0.0, 0.0),
    vec3( 0.0,-1.0, 0.0),
    vec3( 0.0, 1.0, 0.0),
    vec3( 0.0, 0.0,-1.0),
    vec3( 0.0, 0.0, 1.0)
);

const ivec3 FACE_INORMALS[6] = ivec3[6](
    ivec3(-1, 0, 0),
    ivec3( 1, 0, 0),
    ivec3( 0,-1, 0),
    ivec3( 0, 1, 0),
    ivec3( 0, 0,-1),
    ivec3( 0, 0, 1)
);

bool quarterOccupied(uvec2 qMask, ivec3 c) {
    uint bitIdx = uint(c.x + (c.z << 2) + (c.y << 4));
    uint word = (bitIdx < 32u) ? qMask.x : qMask.y;
    return ((word >> (bitIdx & 31u)) & 1u) != 0u;
}

bool fineOccupied(uint brickBase, uvec2 qMask, ivec3 c) {
    if (!quarterOccupied(qMask, c >> 1)) {
        return false;
    }
    uint bitIdx = uint(c.x + (c.z << 3));
    uint layerOff = brickBase + 9u + uint(c.y << 1) + (bitIdx >> 5u);
    return ((u_Bricks[layerOff] >> (bitIdx & 31u)) & 1u) != 0u;
}

bool cellOccupiedInBounds(bool isFine, uint brickBase, uvec2 qMask, ivec3 c, int res) {
    if (any(lessThan(c, ivec3(0))) || any(greaterThanEqual(c, ivec3(res)))) {
        return false;
    }
    return isFine ? fineOccupied(brickBase, qMask, c) : quarterOccupied(qMask, c);
}

vec3 unpackLight16(uint packed16) {
    float bl = float(packed16 & 0xFu);
    float sl = float((packed16 >> 4u) & 0xFu);
    float ao = float((packed16 >> 8u) & 0xFFu) * (1.0 / 255.0);
    return vec3(bl, sl, ao);
}

vec3 fetchOuterLight(uint brickBase, uint dir3d) {
    uint word = u_Bricks[brickBase + 3u + (dir3d >> 1u)];
    uint halfWord = ((dir3d & 1u) == 0u) ? (word & 0xFFFFu) : (word >> 16u);
    return unpackLight16(halfWord);
}

float computeMicroAo(bool isFine, uint brickBase, uvec2 qMask, ivec3 hitCell, int hitFace, vec3 hitLocal, int res) {
    ivec3 n = FACE_INORMALS[hitFace];
    ivec3 front = hitCell + n;
    if (any(lessThan(front, ivec3(0))) || any(greaterThanEqual(front, ivec3(res)))) {
        return 1.0;
    }
    int axis = hitFace >> 1;
    ivec3 t1 = (axis == 0) ? ivec3(0, 1, 0) : ivec3(1, 0, 0);
    ivec3 t2 = (axis == 2) ? ivec3(0, 1, 0) : ivec3(0, 0, 1);

    vec3 cellF = clamp(hitLocal * float(res) - vec3(hitCell), 0.0, 1.0);
    float fu = (axis == 0) ? cellF.y : cellF.x;
    float fv = (axis == 2) ? cellF.y : cellF.z;

    float occ = 0.0;
    if (cellOccupiedInBounds(isFine, brickBase, qMask, front - t1, res)) occ += (1.0 - fu);
    if (cellOccupiedInBounds(isFine, brickBase, qMask, front + t1, res)) occ += fu;
    if (cellOccupiedInBounds(isFine, brickBase, qMask, front - t2, res)) occ += (1.0 - fv);
    if (cellOccupiedInBounds(isFine, brickBase, qMask, front + t2, res)) occ += fv;

    return clamp(1.0 - occ * 0.14, 0.76, 1.0);
}

float getFogDistance(vec3 pos) {
    if (u_FogShape == 0) {
        return length(pos);
    }
    return max(length(pos.xz), abs(pos.y));
}

vec4 applyFog(vec4 color, vec3 camRelPos) {
    if (u_FogEnabled == 0 || u_FogColor.a <= 0.0) {
        return color;
    }
    float dist = getFogDistance(camRelPos);
    if (dist <= u_FogStart) {
        return color;
    }
    float factor = (dist < u_FogEnd) ? smoothstep(u_FogStart, u_FogEnd, dist) : 1.0;
    vec3 blended = mix(color.rgb, u_FogColor.rgb, factor * u_FogColor.a);
    return vec4(blended, color.a);
}

void main() {
    // Compute NaN-safe smooth ray direction & screen-space derivatives in uniform control flow before any discard.
    vec3 rd = v_CamRelPos * inversesqrt(max(dot(v_CamRelPos, v_CamRelPos), 1e-12));
    vec3 dRdDx = dFdx(rd);
    vec3 dRdDy = dFdy(rd);
    vec3 ro = -v_BlockOriginCamRel;

    uint base = v_BrickOffset;
    int brickBufLen = u_Bricks.length();
    if (int(base) + 9 > brickBufLen) {
        discard;
    }

    uint header0 = u_Bricks[base];
    uint flags = (header0 >> 12u) & 0xFu;
    uint materialId = header0 >> 16u;
    bool isFine = (flags & 1u) != 0u;
    bool useMips = (flags & 4u) != 0u;

    if ((isFine && int(base) + 25 > brickBufLen) || int(materialId * 6u) + 6 > u_Materials.length()) {
        discard;
    }

    uint bounds = u_Bricks[base + 1u];
    ivec3 bMin8 = ivec3(int(bounds & 0xFu), int((bounds >> 8u) & 0xFu), int((bounds >> 16u) & 0xFu));
    ivec3 bMax8 = ivec3(int((bounds >> 4u) & 0xFu), int((bounds >> 12u) & 0xFu), int((bounds >> 20u) & 0xFu));

    int res = isFine ? 8 : 4;
    float invRes = isFine ? 0.125 : 0.25;
    ivec3 bMin = isFine ? bMin8 : (bMin8 >> 1);
    ivec3 bMax = isFine ? bMax8 : (bMax8 >> 1);
    if (any(greaterThanEqual(bMin, bMax)) || any(lessThan(bMin, ivec3(0))) || any(greaterThan(bMax, ivec3(res)))) {
        discard;
    }

    vec3 safeRd = vec3(
        abs(rd.x) > 1e-7 ? rd.x : (rd.x >= 0.0 ? 1e-7 : -1e-7),
        abs(rd.y) > 1e-7 ? rd.y : (rd.y >= 0.0 ? 1e-7 : -1e-7),
        abs(rd.z) > 1e-7 ? rd.z : (rd.z >= 0.0 ? 1e-7 : -1e-7)
    );
    vec3 invRd = 1.0 / safeRd;

    vec3 boxMin = vec3(bMin) * invRes;
    vec3 boxMax = vec3(bMax) * invRes;
    vec3 t0 = (boxMin - ro) * invRd;
    vec3 t1 = (boxMax - ro) * invRd;
    vec3 tNearV = min(t0, t1);
    vec3 tFarV = max(t0, t1);

    float tEnter = max(tNearV.x, max(tNearV.y, tNearV.z));
    float tExit = min(tFarV.x, min(tFarV.y, tFarV.z));
    float tStart = max(tEnter, 0.0);
    if (tExit < tStart) {
        discard;
    }

    int hitAxis;
    if (tNearV.x >= tNearV.y && tNearV.x >= tNearV.z) {
        hitAxis = 0;
    } else if (tNearV.y >= tNearV.z) {
        hitAxis = 1;
    } else {
        hitAxis = 2;
    }

    uvec2 qMask = uvec2(u_Bricks[base + 7u], u_Bricks[base + 8u]);

    float eps = min(1e-4, (tExit - tStart) * 0.25);
    vec3 pStart = (ro + rd * (tStart + eps)) * float(res);
    ivec3 cell = clamp(ivec3(floor(pStart)), bMin, bMax - ivec3(1));

    ivec3 stepDir = ivec3(rd.x >= 0.0 ? 1 : -1, rd.y >= 0.0 ? 1 : -1, rd.z >= 0.0 ? 1 : -1);
    vec3 tDelta = abs(invRd) * invRes;
    vec3 nextBoundary = vec3(cell + ivec3(greaterThan(stepDir, ivec3(0)))) * invRes;
    vec3 tMax = (nextBoundary - ro) * invRd;

    float hitT = tStart;
    bool hit = false;
    int maxSteps = isFine ? 24 : 12;

    for (int i = 0; i < maxSteps; i++) {
        bool occupied = isFine ? fineOccupied(base, qMask, cell) : quarterOccupied(qMask, cell);
        if (occupied) {
            hit = true;
            break;
        }
        if (tMax.x < tMax.y) {
            if (tMax.x < tMax.z) {
                hitT = tMax.x;
                cell.x += stepDir.x;
                tMax.x += tDelta.x;
                hitAxis = 0;
            } else {
                hitT = tMax.z;
                cell.z += stepDir.z;
                tMax.z += tDelta.z;
                hitAxis = 2;
            }
        } else {
            if (tMax.y < tMax.z) {
                hitT = tMax.y;
                cell.y += stepDir.y;
                tMax.y += tDelta.y;
                hitAxis = 1;
            } else {
                hitT = tMax.z;
                cell.z += stepDir.z;
                tMax.z += tDelta.z;
                hitAxis = 2;
            }
        }
        if (any(lessThan(cell, bMin)) || any(greaterThanEqual(cell, bMax))) {
            break;
        }
    }

    if (!hit) {
        discard;
    }

    int hitStep = (hitAxis == 0) ? stepDir.x : ((hitAxis == 1) ? stepDir.y : stepDir.z);
    int hitFace = (hitAxis << 1) + ((hitStep < 0) ? 1 : 0);
    uint dir3d = FACE_TO_DIR3D[hitFace];
    vec3 normal = FACE_NORMALS[hitFace];

    // Exact hit point in camera-relative and block-local space
    vec3 hitCamRel = rd * hitT;
    vec3 hitLocal = clamp(ro + hitCamRel, 0.0, 1.0);

    // Compute exact clip-space depth without gl_DepthRange driver uniform (safe across [-1,1] and [0,1] clip control)
    vec4 hitClip = u_ProjectionMatrix * u_ModelViewMatrix * vec4(hitCamRel, 1.0);
    if (hitClip.w <= 1e-5) {
        discard;
    }
    float ndcZ = hitClip.z / hitClip.w;
    float fragDepth = (u_ZeroToOneDepth != 0) ? ndcZ : (ndcZ * 0.5 + 0.5);
    if (isnan(fragDepth) || isinf(fragDepth) || fragDepth < 0.0 || fragDepth > 1.0) {
        discard;
    }
#ifdef MICROVOXEL_CONSERVATIVE_DEPTH
    gl_FragDepth = clamp(max(fragDepth, gl_FragCoord.z), 0.0, 1.0);
#else
    gl_FragDepth = fragDepth;
#endif

    // Analytical plane-projected ray differentials for seamless mipmap selection
    float ndotRd = dot(normal, rd);
    float invNdotRd = (abs(ndotRd) > 0.05) ? (1.0 / ndotRd) : (ndotRd >= 0.0 ? 20.0 : -20.0);
    vec3 dPosDx = hitT * (dRdDx - rd * (dot(normal, dRdDx) * invNdotRd));
    vec3 dPosDy = hitT * (dRdDy - rd * (dot(normal, dRdDy) * invNdotRd));

    MaterialFace mf = u_Materials[materialId * 6u + dir3d];
    vec4 local4 = vec4(hitLocal, 1.0);
    vec2 uv = vec2(dot(mf.uBasis, local4), dot(mf.vBasis, local4));
    uv = clamp(uv, mf.uvClamp.xy, mf.uvClamp.zw);

    vec4 texColor;
    if (useMips) {
        vec2 dUVdx = vec2(dot(mf.uBasis.xyz, dPosDx), dot(mf.vBasis.xyz, dPosDx));
        vec2 dUVdy = vec2(dot(mf.uBasis.xyz, dPosDy), dot(mf.vBasis.xyz, dPosDy));
        if (any(isnan(dUVdx)) || any(isnan(dUVdy)) || any(isinf(dUVdx)) || any(isinf(dUVdy))) {
            texColor = textureLod(u_BlockTex, uv, 0.0);
        } else {
            texColor = textureGrad(u_BlockTex, uv, dUVdx, dUVdy);
        }
    } else {
        texColor = textureLod(u_BlockTex, uv, 0.0);
    }

    // Apply biome tint when face requests tintIndex == 0
    if (mf.meta.x != 0u) {
        uint tintAbgr = u_Bricks[base + 2u];
        vec3 tintRgb = vec3(
            float(tintAbgr & 0xFFu),
            float((tintAbgr >> 8u) & 0xFFu),
            float((tintAbgr >> 16u) & 0xFFu)
        ) * (1.0 / 255.0);
        texColor.rgb *= tintRgb;
    }

    // Blend outer face light & interior block light by inset depth, matching SodiumDirectMesher
    float axisCoord = (hitAxis == 0) ? hitLocal.x : ((hitAxis == 1) ? hitLocal.y : hitLocal.z);
    float insetDepth = ((hitFace & 1) == 1) ? (1.0 - axisCoord) : axisCoord;
    vec3 outLight = fetchOuterLight(base, dir3d);
    vec3 inLight = unpackLight16(u_Bricks[base + 6u] & 0xFFFFu);
    vec3 blendedLight = mix(outLight, inLight, insetDepth);

    vec2 lmUv = (clamp(blendedLight.xy, 0.0, 15.0) + 0.5) * (1.0 / 16.0);
    vec3 lightColor = texture(u_LightTex, lmUv).rgb;

    float dirShade = (mf.meta.y != 0u) ? u_DirShade[dir3d] : 1.0;
    float microAo = computeMicroAo(isFine, base, qMask, cell, hitFace, hitLocal, res);
    float finalShade = blendedLight.z * dirShade * microAo;

    vec4 shaded = vec4(texColor.rgb * lightColor * finalShade, 1.0);
    vec4 outColor = applyFog(shaded, hitCamRel);
    vec3 rgb = outColor.rgb;
    if (any(isnan(rgb)) || any(isinf(rgb))) {
        rgb = vec3(0.0);
    }
    // Sanitize against NaN/Inf/negative values when rendering into GL_RGBA16F HDR targets (Veil Bloom / XeSS / NSS).
    fragColor = vec4(clamp(rgb, vec3(0.0), vec3(16.0)), 1.0);
}
