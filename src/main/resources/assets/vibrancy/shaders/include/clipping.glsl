float convertUnsignedDepth(float depth) {
    #ifdef ZERO_TO_ONE
    return depth;
    #else
    return depth * 2 - 1;
    #endif
}

float convertSignedDepth(float depth) {
    #ifdef ZERO_TO_ONE
    return depth * 0.5 + 0.5;
    #else
    return depth;
    #endif
}