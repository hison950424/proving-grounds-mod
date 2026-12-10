#version 330
#extension GL_ARB_separate_shader_objects : require

// 高倍鏡開鏡周邊徑向模糊＋微幅暗角（Proving Grounds）
// 鏡框視窗（畫面正中心、半徑＝畫面高度 × WindowFrac，寬螢幕／超寬螢幕都是正圓）內 mask＝0，輸出與原畫面逐像素相同（100% 清晰）；
// 視窗外經羽化帶漸進到全模糊。可分離高斯：第一趟水平、第二趟垂直（第二趟順便疊暗角）。

uniform sampler2D InSampler;

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
};

layout(std140) uniform AdsBlurConfig {
    vec4 BlurParams;   // xy＝模糊方向，z＝最大半徑（像素），w＝強度 0..1
    vec4 ShapeParams;  // x＝暗角強度，y＝視窗半徑／畫面高，z＝羽化寬度／畫面高，w＝>0.5 時套暗角
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    vec2 px = (texCoord - 0.5) * OutSize;
    float dist = length(px);
    // 一律以畫面高度為基準（與 3D 薄鏡框一樣：垂直 FOV 固定，鏡框半徑＝畫面半高的固定比例）
    float screenH = OutSize.y;
    float win = ShapeParams.y * screenH;
    float feather = max(1.0, ShapeParams.z * screenH);
    float mask = smoothstep(win, win + feather, dist);

    vec4 center = texture(InSampler, texCoord);
    vec3 color = center.rgb;
    float radius = BlurParams.z * BlurParams.w * mask;
    if (radius > 0.05) {
        vec2 stepUv = BlurParams.xy * (radius * 0.25) / InSize;
        vec3 sum = color;
        float wsum = 1.0;
        for (int i = 1; i <= 4; i++) {
            float w = exp(-float(i * i) / 8.0);
            sum += texture(InSampler, texCoord + stepUv * float(i)).rgb * w;
            sum += texture(InSampler, texCoord - stepUv * float(i)).rgb * w;
            wsum += 2.0 * w;
        }
        color = sum / wsum;
    }

    if (ShapeParams.w > 0.5) {
        float far = length(OutSize * 0.5);
        float v = smoothstep(win, far, dist);
        color *= 1.0 - ShapeParams.x * BlurParams.w * v;
    }
    fragColor = vec4(color, center.a);
}
