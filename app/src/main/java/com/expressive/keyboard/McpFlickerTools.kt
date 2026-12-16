package com.expressive.keyboard

/*
 * 12.2.0 beta 37, PocketLight MCP: scene_flicker.
 *
 * The Studio checks the scene it shows for surfaces that lie in the same place (see [SceneFlicker]) and shows a small warning at the top left of the
 * scene. This tool gives an AI the same numbers, so it can find and fix the objects that flicker without seeing the screen. It changes nothing,
 * needs no Write switch, and a team slot may call it.
 */
fun mcpFlickerTools(): List<McpTool> = listOf(
    McpTool(
        "scene_flicker", "Read the flicker warning of the Studio scene",
        "Reads the flicker check of the scene the PocketLight Studio shows: how many objects share a surface with another object that looks different (z-fighting, the picture flickers as the camera moves, and both are drawn for nothing), which pairs, where the shared surface is, and which objects are in the most pairs. Also counts identical objects in the same place (drawn twice). Read-only.",
        """{"type":"object","properties":{}}""",
        "Use it when a scene flickers, or after building a map from boxes and planes (a road on the ground, a floor in a slab, walls that overlap). The check runs while the Scene tab of the Studio shows the scene, a second or two after it changes, so open that tab first. It compares the boxes of objects that are not turned (or turned by whole quarter turns); a round model can be reported when its surface does not really meet the other. Objects that look the same (same model, colour and picture) are not counted as flicker. It changes nothing and needs no Write switch.",
        readOnly = true
    ) { _ -> SceneFlickerBoard.text() }
)
