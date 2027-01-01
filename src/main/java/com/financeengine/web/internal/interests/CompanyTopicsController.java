package com.financeengine.web.internal.interests;

import com.financeengine.interests.api.CompanyTopics;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/companies/{id}/topics")
class CompanyTopicsController {

    private final CompanyTopics topics;

    CompanyTopicsController(CompanyTopics topics) {
        this.topics = topics;
    }

    @GetMapping
    List<TopicTagResponse> tags(@PathVariable UUID id) {
        return topics.tags(id).stream().map(TopicTagResponse::of).toList();
    }

    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void replace(@PathVariable UUID id, @RequestBody Map<String, Object> body) {
        topics.replace(id, RequestFields.of(body, "topics").texts("topics"));
    }
}
