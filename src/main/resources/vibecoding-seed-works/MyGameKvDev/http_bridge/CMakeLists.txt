add_executable(archive_http_bridge
  main.cpp
  bridge_client.cpp
  world_init.cpp
  ${CMAKE_SOURCE_DIR}/src/raftClerk/raftServerRpcUtil.cpp
  ${src_common})
target_include_directories(archive_http_bridge PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
target_link_libraries(archive_http_bridge skip_list_on_raft protobuf boost_serialization pthread)
