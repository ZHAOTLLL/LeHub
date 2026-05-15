# powerLayer module placeholder
get_filename_component(SRC_DIR "${CMAKE_CURRENT_SOURCE_DIR}" ABSOLUTE)
aux_source_directory(${SRC_DIR} SRC_LIST)
set(src_powerLayer ${SRC_LIST} CACHE INTERNAL "power layer source files")
