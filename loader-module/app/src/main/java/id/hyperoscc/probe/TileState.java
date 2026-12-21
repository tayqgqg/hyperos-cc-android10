package id.hyperoscc.probe;

/**
 * Removed in v0.39.28 (replaced by TileFix). This empty class only exists so that "unzip -o" over a repo that still has the
 * v0.39.27 TileState.java overwrites it: that file referenced Cards.BRIDGE, which no longer exists, and broke the build.
 * Safe to delete with: git rm loader-module/app/src/main/java/id/hyperoscc/probe/TileState.java
 */
final class TileState {
    private TileState() { }
}
