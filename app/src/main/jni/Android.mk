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

# xatlas (xatlas/, MIT) + kb_mesh_jni: UV packing for the Model editor. Loaded only on an unwrap (see MeshAtlas.kt).
include $(CLEAR_VARS)
LOCAL_MODULE := materialboard_mesh
LOCAL_SRC_FILES := kb_mesh_jni.cpp xatlas/xatlas.cpp meshoptimizer/simplifier.cpp meshoptimizer/allocator.cpp
LOCAL_C_INCLUDES := $(LOCAL_PATH)/xatlas $(LOCAL_PATH)/meshoptimizer
LOCAL_CPPFLAGS := -std=c++17 -fno-rtti -fno-exceptions -fvisibility=hidden -O2 -DNDEBUG -DXA_MULTITHREADED=0 -ffunction-sections -fdata-sections
LOCAL_LDFLAGS := -Wl,--gc-sections
include $(BUILD_SHARED_LIBRARY)
