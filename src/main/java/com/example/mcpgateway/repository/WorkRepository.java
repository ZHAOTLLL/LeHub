package com.example.mcpgateway.repository;

import com.example.mcpgateway.entity.Work;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.elasticsearch.annotations.Query;
import org.springframework.data.elasticsearch.repository.ElasticsearchRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface WorkRepository extends ElasticsearchRepository<Work,Long> {

    @Query("{\"bool\":{\"must\":[{\"term\":{\"status\":1}},{\"term\":{\"deleted\":0}},{\"bool\":{\"should\":[{\"match\":{\"title\":\"?0\"}},{\"match\":{\"content\":\"?0\"}},{\"match\":{\"tags\":\"?0\"}}],\"minimum_should_match\":1}}]}}")
    Page<Work> searchByKeyword(String keyword, Pageable pageable);

    Page<Work> findByStatusAndDeleted(Integer status, Integer deleted, Pageable pageable);

    Page<Work> findByUserIdAndStatusAndDeleted(Long userId, Integer status, Integer deleted, Pageable pageable);

    @Query("{\"bool\":{\"must\":[{\"term\":{\"status\":1}},{\"term\":{\"deleted\":0}},{\"match\":{\"tags\":\"?0\"}}]}}")
    Page<Work> searchByTag(String tag, Pageable pageable);
}
