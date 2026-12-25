LOCAL_PATH := $(call my-dir)

# 12.1.0 alpha 23: link-time optimisation (thin) and removal of unused code for the QuickJS and Lua libraries. Set KB_LTO to 0 if the
# native build ever fails because of it (it only changes how the code is compiled, not what it does).
KB_LTO := 1

include $(CLEAR_VARS)
LOCAL_MODULE := materialboard_quickjs
LOCAL_SRC_FILES := plugin_quickjs.c syntax_js.c quickjs/quickjs.c quickjs/cutils.c quickjs/dtoa.c \
    quickjs/libregexp.c quickjs/libunicode.c
LOCAL_CFLAGS := -D_GNU_SOURCE -DCONFIG_VERSION=\"2026-06-04\" -fvisibility=hidden -O2 -DNDEBUG
LOCAL_LDLIBS := -lm
ifeq ($(KB_LTO),1)
LOCAL_CFLAGS += -flto=thin -ffunction-sections -fdata-sections
LOCAL_LDFLAGS += -flto=thin -Wl,--gc-sections
endif
include $(BUILD_SHARED_LIBRARY)

include $(CLEAR_VARS)
LOCAL_MODULE := materialboard_lua
LOCAL_SRC_FILES := plugin_lua.c syntax_lua.c lua_helpers.c \
    lua/lapi.c lua/lcode.c lua/lctype.c lua/ldebug.c lua/ldo.c lua/ldump.c lua/lfunc.c lua/lgc.c lua/llex.c \
    lua/lmem.c lua/lobject.c lua/lopcodes.c lua/lparser.c lua/lstate.c lua/lstring.c lua/ltable.c lua/ltm.c \
    lua/lundump.c lua/lvm.c lua/lzio.c lua/lauxlib.c lua/lbaselib.c lua/lcorolib.c lua/lmathlib.c lua/lstrlib.c \
    lua/ltablib.c lua/lutf8lib.c
# -ffp-contract=off: kb.noise (lua_helpers.c) must give the very numbers of the Lua code, so no multiply and add may be fused into one rounding
LOCAL_CFLAGS := -std=gnu99 -fvisibility=hidden -O2 -DNDEBUG -DLUA_USE_POSIX -ffp-contract=off
LOCAL_LDLIBS := -lm
ifeq ($(KB_LTO),1)
LOCAL_CFLAGS += -flto=thin -ffunction-sections -fdata-sections
LOCAL_LDFLAGS += -flto=thin -Wl,--gc-sections
endif
include $(BUILD_SHARED_LIBRARY)

# Jolt Physics (jolt/, MIT) + kb_physics: kb.physics for mods. Loaded only when a mod asks for physics (see PluginPhysics.kt).
include $(CLEAR_VARS)
LOCAL_MODULE := materialboard_jolt
JOLT_SOURCES := $(shell cd $(LOCAL_PATH) && find jolt/Jolt -name '*.cpp' | sort)
LOCAL_SRC_FILES := kb_physics.cpp kb_physics_jni.cpp $(JOLT_SOURCES)
LOCAL_C_INCLUDES := $(LOCAL_PATH)/jolt
LOCAL_CPPFLAGS := -std=c++17 -fno-rtti -fno-exceptions -fvisibility=hidden -O2 -DNDEBUG -ffunction-sections -fdata-sections
LOCAL_LDFLAGS := -Wl,--gc-sections
include $(BUILD_SHARED_LIBRARY)

# Recast + Detour (recast/, zlib) + kb_nav: kb.nav (navigation meshes) for mods. Loaded only when a mod asks for it (see PluginNav.kt).
# Only the Recast/ and Detour/ folders of recastnavigation are in the tree: no crowd, no tile cache, no debug drawing.
include $(CLEAR_VARS)
LOCAL_MODULE := materialboard_nav
NAV_SOURCES := $(shell cd $(LOCAL_PATH) && find recast/Recast/Source recast/Detour/Source -name '*.cpp' | sort)
LOCAL_SRC_FILES := kb_nav.cpp kb_nav_jni.cpp $(NAV_SOURCES)
LOCAL_C_INCLUDES := $(LOCAL_PATH)/recast/Recast/Include $(LOCAL_PATH)/recast/Detour/Include
LOCAL_CPPFLAGS := -std=c++17 -fno-rtti -fno-exceptions -fvisibility=hidden -O2 -DNDEBUG -ffunction-sections -fdata-sections
LOCAL_LDFLAGS := -Wl,--gc-sections
include $(BUILD_SHARED_LIBRARY)

# Manifold (manifold/, Apache-2.0): cut, join and intersect for the Model editor. Linked into materialboard_mesh. It needs exceptions.
include $(CLEAR_VARS)
LOCAL_MODULE := kb_manifold
LOCAL_SRC_FILES := manifold/src/boolean2.cpp manifold/src/boolean2_diagnostics.cpp manifold/src/boolean2_offset.cpp \
    manifold/src/boolean2_predicates.cpp manifold/src/boolean2_sweep.cpp manifold/src/boolean3.cpp \
    manifold/src/boolean_result.cpp manifold/src/constructors.cpp manifold/src/cross_section.cpp \
    manifold/src/csg_tree.cpp manifold/src/edge_op.cpp manifold/src/execution_impl.cpp \
    manifold/src/face_op.cpp manifold/src/impl.cpp manifold/src/manifold.cpp \
    manifold/src/minkowski.cpp manifold/src/polygon.cpp manifold/src/properties.cpp \
    manifold/src/quickhull.cpp manifold/src/sdf.cpp manifold/src/smoothing.cpp \
    manifold/src/sort.cpp manifold/src/subdivision.cpp manifold/src/tree2d.cpp
LOCAL_C_INCLUDES := $(LOCAL_PATH)/manifold/include
MANIFOLD_DEFS := -DMANIFOLD_PAR=-1 -DMANIFOLD_NO_IOSTREAM -DMANIFOLD_NO_FILESYSTEM
LOCAL_CPPFLAGS := -std=c++17 -fno-rtti -fexceptions -fvisibility=hidden -O2 -DNDEBUG -ffp-contract=off -ffunction-sections -fdata-sections $(MANIFOLD_DEFS)
LOCAL_EXPORT_C_INCLUDES := $(LOCAL_PATH)/manifold/include
LOCAL_EXPORT_CPPFLAGS := $(MANIFOLD_DEFS)
include $(BUILD_STATIC_LIBRARY)

# xatlas (xatlas/, MIT) + kb_mesh_jni: UV packing for the Model editor. Loaded only on an unwrap (see MeshAtlas.kt).
include $(CLEAR_VARS)
LOCAL_MODULE := materialboard_mesh
LOCAL_SRC_FILES := kb_mesh_jni.cpp kb_boolean_jni.cpp xatlas/xatlas.cpp meshoptimizer/simplifier.cpp meshoptimizer/allocator.cpp \
    meshoptimizer/vcacheoptimizer.cpp meshoptimizer/vfetchoptimizer.cpp
LOCAL_STATIC_LIBRARIES := kb_manifold
LOCAL_C_INCLUDES := $(LOCAL_PATH)/xatlas $(LOCAL_PATH)/meshoptimizer
LOCAL_CPPFLAGS := -std=c++17 -fno-rtti -fexceptions -fvisibility=hidden -O2 -DNDEBUG -DXA_MULTITHREADED=0 -ffunction-sections -fdata-sections
LOCAL_LDFLAGS := -Wl,--gc-sections
include $(BUILD_SHARED_LIBRARY)

# kb_pt: a tiny path tracer for the Diagnostics "Path tracing test" (12.2.0 beta 76). It is a benchmark, not a renderer: it counts rays per second.
# Loaded only when the test starts (see PtBench.kt).
include $(CLEAR_VARS)
LOCAL_MODULE := materialboard_pt
LOCAL_SRC_FILES := kb_pt.cpp kb_pt_jni.cpp
LOCAL_CPPFLAGS := -std=c++17 -fno-rtti -fno-exceptions -fvisibility=hidden -O2 -DNDEBUG -ffunction-sections -fdata-sections
LOCAL_LDFLAGS := -Wl,--gc-sections
include $(BUILD_SHARED_LIBRARY)

# kb_bake: the lightmap baker behind kb.bake (12.2.0 beta 77). Plain C++ (no third-party code), loaded the first time a mod asks for it (see PluginBake.kt).
include $(CLEAR_VARS)
LOCAL_MODULE := materialboard_bake
LOCAL_SRC_FILES := kb_bake.cpp kb_bake_jni.cpp
LOCAL_CPPFLAGS := -std=c++17 -fno-rtti -fno-exceptions -fvisibility=hidden -O2 -DNDEBUG -ffunction-sections -fdata-sections
LOCAL_LDFLAGS := -Wl,--gc-sections
include $(BUILD_SHARED_LIBRARY)

# swipekb (from upstream Expressive Keyboard 11.3.4, MIT; model licence in assets/ml): the neural net that re-orders swipe results.
include $(CLEAR_VARS)
LOCAL_MODULE := materialboard_swipe
LOCAL_SRC_FILES := neural_swipe_jni.cpp swipekb/swipe_net.cpp swipekb/swipe_layout.cpp
LOCAL_C_INCLUDES := $(LOCAL_PATH)
LOCAL_CPPFLAGS := -std=c++17 -O3 -ffast-math -fvisibility=hidden
LOCAL_LDLIBS := -lm
include $(BUILD_SHARED_LIBRARY)
