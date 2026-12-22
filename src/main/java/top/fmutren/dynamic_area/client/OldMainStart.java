package top.fmutren.dynamic_area.client;

/** 子岛接替主岛的转场中，新主岛被新内容打断时，它此刻所在的画面位置。 */
record OldMainStart(float centerX, float centerY, float width, float height, float contentShiftX) {
}
