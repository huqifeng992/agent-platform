package com.agentplatform.server.config;

import com.agentplatform.app.segment.SegmentAgent;
import com.agentplatform.core.model.DemoModelGateway;
import com.agentplatform.core.model.LangChain4jModelGateway;
import com.agentplatform.core.model.LlmConfig;
import com.agentplatform.core.model.ModelGateway;
import com.agentplatform.marketing.data.SyntheticDataGenerator;
import com.agentplatform.marketing.data.SyntheticUser;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/** 组装平台 Bean：模型网关（LangChain4j / 离线演示）、合成数据集、圈选 Agent。 */
@Configuration
public class AgentConfiguration {

    @Bean
    public ModelGateway modelGateway(AgentProperties properties) {
        AgentProperties.Llm llm = properties.llm();
        if (llm == null) {
            throw new IllegalStateException("缺少 agent.llm 配置");
        }
        if ("fake".equalsIgnoreCase(llm.provider())) {
            return new DemoModelGateway();
        }
        if (llm.provider() != null && !llm.provider().isBlank()
                && !"openai".equalsIgnoreCase(llm.provider())) {
            throw new IllegalStateException("不支持的 LLM_PROVIDER: " + llm.provider() + "（可选: openai / fake）");
        }
        LlmConfig config = new LlmConfig(llm.baseUrl(), llm.apiKey(), llm.modelName(),
                llm.temperature(), llm.maxTokens(), llm.timeoutSeconds(), llm.maxRetries());
        return LangChain4jModelGateway.from(config);
    }

    @Bean
    public SegmentAgent segmentAgent(ModelGateway modelGateway, AgentProperties properties) {
        List<SyntheticUser> dataset = new SyntheticDataGenerator()
                .generate(properties.datasetSize(), properties.seed());
        return SegmentAgent.create(modelGateway, dataset, properties.maxAttempts(), properties.sampleSize());
    }
}
