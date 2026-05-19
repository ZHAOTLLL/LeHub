package com.example.mcpgateway.repository;

import com.example.mcpgateway.entity.ProjectCodeChunk;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.elasticsearch.annotations.Query;
import org.springframework.data.elasticsearch.repository.ElasticsearchRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ProjectCodeChunkRepository extends ElasticsearchRepository<ProjectCodeChunk, String> {

    void deleteByProjectKey(String projectKey);

    Page<ProjectCodeChunk> findByProjectKey(String projectKey, Pageable pageable);

    @Query("{\"bool\":{\"filter\":[{\"term\":{\"projectKey\":\"?0\"}}],\"must\":[{\"multi_match\":{\"query\":\"?1\",\"fields\":[\"fileName^6\",\"filePath^5\",\"symbols^4\",\"category^3\",\"language^2\",\"extension^2\",\"content\"],\"type\":\"best_fields\",\"operator\":\"or\"}}]}}")
    Page<ProjectCodeChunk> searchByProjectKey(String projectKey, String query, Pageable pageable);
}
