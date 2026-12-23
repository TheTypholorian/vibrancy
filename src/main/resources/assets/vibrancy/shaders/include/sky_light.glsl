// Takes [-1, 1], returns [-1, 1]
vec3 skyLightFisheye(vec3 pos) {
    float power = 15.0; // TODO
    vec3 apos = abs(pos);
    return sign(pos) * (((1 + power) * apos) / (1 + power * apos));
}