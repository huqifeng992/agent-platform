package com.agentplatform.server.web;

import com.agentplatform.app.segment.SegmentAgent;
import com.agentplatform.app.segment.SegmentAgentResult;
import com.agentplatform.core.model.ModelGateway;
import com.agentplatform.marketing.tag.TagCatalog;
import com.agentplatform.marketing.tag.TagDefinition;
import com.agentplatform.server.config.AgentProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 人群圈选 Agent 对外 API。 */
@RestController
@RequestMapping("/api")
public class SegmentController {

    private final SegmentAgent segmentAgent;
    private final ModelGateway modelGateway;
    private final AgentProperties properties;

    public SegmentController(SegmentAgent segmentAgent, ModelGateway modelGateway, AgentProperties properties) {
        this.segmentAgent = segmentAgent;
        this.modelGateway = modelGateway;
        this.properties = properties;
    }

    @PostMapping("/segment/generate")
    public GenerateSegmentResponse generate(@RequestBody(required = false) GenerateSegmentRequest request) {
        if (request == null || request.query() == null || request.query().isBlank()) {
            throw new IllegalArgumentException("query 不能为空");
        }
        SegmentAgentResult result = segmentAgent.generate(request.query().trim());
        return GenerateSegmentResponse.from(result);
    }

    @GetMapping("/tags")
    public List<TagDefinition> tags() {
        return TagCatalog.all();
    }

    @GetMapping("/meta")
    public MetaResponse meta() {
        String provider = properties.llm() == null ? "" : properties.llm().provider();
        return new MetaResponse(modelGateway.modelName(), provider, properties.datasetSize(), properties.maxAttempts());
    }
}
