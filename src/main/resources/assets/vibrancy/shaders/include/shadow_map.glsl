float directionToDistance(vec3 dir) {
    return max(max(abs(dir.x), abs(dir.y)), abs(dir.z));
}

vec3 faceAndDirectionToShadowCoords(vec3 dir, int face) {
    if (face == 0) return vec3(-dir.z, -dir.y, dir.x);
    if (face == 1) return vec3(dir.z, -dir.y, -dir.x);
    if (face == 2) return vec3(dir.x, dir.z, dir.y);
    if (face == 3) return vec3(dir.x, -dir.z, -dir.y);
    if (face == 4) return vec3(dir.x, -dir.y, dir.z);
    return vec3(-dir.x, -dir.y, -dir.z);
}