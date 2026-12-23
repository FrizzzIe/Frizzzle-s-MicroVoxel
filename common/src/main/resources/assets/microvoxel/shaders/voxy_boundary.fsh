#version 460 core

layout(binding = 0, std140) uniform SceneUniform {
    mat4 MVP;
    ivec4 cameraBlockPos;
    vec4 negInnerBlock;
};

in vec3 microvoxelBoundaryPosition;

layout(binding = 0) uniform sampler2D microvoxelNativeDepth;
layout(location = 20) uniform mat4 microvoxelNativeToLodClip;
layout(location = 24) uniform ivec2 microvoxelViewportSize;
layout(location = 25) uniform int microvoxelNativeDepthReady;

float screenDepth(vec4 clip) {
    float depth = clip.z / clip.w;
#ifndef USE_ZERO_ONE_DEPTH
    depth = depth * 0.5 + 0.5;
#endif
    return gl_DepthRange.near + gl_DepthRange.diff * clamp(depth, 0.0, 1.0);
}

void main() {
    vec3 ray = microvoxelBoundaryPosition - negInnerBlock.xyz;
    vec3 normal = normalize(cross(dFdx(ray), dFdy(ray)));
    float planeDistance = abs(dot(ray, normal));

    float exitDepth = screenDepth(MVP * vec4(microvoxelBoundaryPosition, 1.0));
    bool nearPriority = microvoxelNativeDepthReady == 0;
    if (microvoxelNativeDepthReady != 0) {
        ivec2 size = textureSize(microvoxelNativeDepth, 0);
        ivec2 pixel = clamp(ivec2(gl_FragCoord.xy * vec2(size) / vec2(microvoxelViewportSize)), ivec2(0), size - 1);
        float nativeDepth = texelFetch(microvoxelNativeDepth, pixel, 0).r;
        if (nativeDepth < 1.0) {
            vec2 ndc = (vec2(pixel) + 0.5) / vec2(size) * 2.0 - 1.0;
            // Native and Voxy use different near/far planes; raw depth values cannot be compared.
            float nativeLodDepth = screenDepth(microvoxelNativeToLodClip * vec4(ndc, nativeDepth * 2.0 - 1.0, 1.0));
#ifdef USE_REVERSE_Z
            nearPriority = nativeLodDepth >= exitDepth - 2.0 / 16777215.0;
#else
            nearPriority = nativeLodDepth <= exitDepth + 2.0 / 16777215.0;
#endif
        }
    }
    if (nearPriority) {
        // Never expose the overlap under existing near geometry. Include two D24 steps so a
        // coplanar LOD face cannot win through rounding as the camera or TAA jitter changes.
#ifdef USE_REVERSE_Z
        gl_FragDepth = max(0.0, exitDepth - 2.0 / 16777215.0);
#else
        gl_FragDepth = min(1.0, exitDepth + 2.0 / 16777215.0);
#endif
        return;
    }

    // Fill only pixels without near geometry inside this section. Keep the box's raster coverage
    // so adjacent sections cannot open internal seams, including at grazing angles.
    if (planeDistance <= 1.0) {
#ifdef USE_REVERSE_Z
        gl_FragDepth = 1.0;
#else
        gl_FragDepth = 0.0;
#endif
        return;
    }
    vec3 position = negInnerBlock.xyz + ray * (1.0 - 1.0 / planeDistance);
    gl_FragDepth = screenDepth(MVP * vec4(position, 1.0));
}
