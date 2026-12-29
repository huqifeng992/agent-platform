package com.agentplatform.server.config;

import com.agentplatform.app.segment.SegmentAgent;
import com.agentplatform.app.segment.workflow.MarketingTools;
import com.agentplatform.app.segment.workflow.PlanPolicy;
import com.agentplatform.app.segment.workflow.SegmentPlanRepository;
import com.agentplatform.app.segment.workflow.SegmentPlanWorkflowFactory;
import com.agentplatform.core.model.DemoModelGateway;
import com.agentplatform.core.model.LangChain4jModelGateway;
import com.agentplatform.core.model.LlmConfig;
import com.agentplatform.core.model.ModelGateway;
import com.agentplatform.core.workflow.InMemoryRunStore;
import com.agentplatform.core.workflow.WorkflowRegistry;
import com.agentplatform.core.workflow.WorkflowRuntime;
import com.agentplatform.marketing.data.SyntheticDataGenerator;
import com.agentplatform.marketing.engine.SegmentEngine;
import com.agentplatform.marketing.guard.SegmentValidator;
import com.agentplatform.observe.TokenLedger;
import com.agentplatform.tools.ToolRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 组装平台 Bean：模型网关、合成数据集、领域内核、工具注册中心、工作流运行时与圈选 Agent。 */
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
    public SyntheticDataset syntheticDataset(AgentProperties properties) {
        return new SyntheticDataset(new SyntheticDataGenerator()
                .generate(properties.datasetSize(), properties.seed()));
    }

    @Bean
    public SegmentValidator segmentValidator() {
        return new SegmentValidator();
    }

    @Bean
    public SegmentEngine segmentEngine(SegmentValidator segmentValidator) {
        return new SegmentEngine(segmentValidator);
    }

    @Bean
    public SegmentAgent segmentAgent(ModelGateway modelGateway, SyntheticDataset dataset, AgentProperties properties) {
        return SegmentAgent.create(modelGateway, dataset.users(), properties.maxAttempts(), properties.sampleSize());
    }

    @Bean
    public SegmentPlanRepository segmentPlanRepository() {
        return new SegmentPlanRepository();
    }

    @Bean
    public ToolRegistry toolRegistry(SegmentValidator validator, SegmentEngine engine,
                                     SyntheticDataset dataset, AgentProperties properties,
                                     SegmentPlanRepository planRepository) {
        ToolRegistry registry = new ToolRegistry();
        MarketingTools.register(registry, validator, engine, dataset.users(),
                properties.sampleSize(), planRepository);
        return registry;
    }

    @Bean
    public TokenLedger tokenLedger() {
        return new TokenLedger();
    }

    @Bean
    public WorkflowRegistry workflowRegistry(SegmentAgent segmentAgent, ToolRegistry toolRegistry,
                                             AgentProperties properties) {
        PlanPolicy policy = new PlanPolicy(properties.plan().unitCostYuan(), properties.plan().budgetCapYuan());
        WorkflowRegistry registry = new WorkflowRegistry();
        registry.register(SegmentPlanWorkflowFactory.create(segmentAgent, toolRegistry, policy));
        return registry;
    }

    @Bean
    public WorkflowRuntime workflowRuntime(WorkflowRegistry workflowRegistry, TokenLedger tokenLedger) {
        return new WorkflowRuntime(workflowRegistry, new InMemoryRunStore(), tokenLedger);
    }
}
