float convertDepth(float depth) {
    #ifdef ZERO_TO_ONE
    return depth;
    #else
    return depth * 2 - 1;
    #endif
}