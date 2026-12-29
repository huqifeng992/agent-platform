package com.agentplatform.marketing.data;

import com.agentplatform.marketing.tag.TagCatalog;
import com.agentplatform.marketing.tag.TagDefinition;
import com.agentplatform.marketing.tag.TagType;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SyntheticDataGeneratorTest {

    private final SyntheticDataGenerator generator = new SyntheticDataGenerator();

    @Test
    void generatesRequestedCountWithSequentialIds() {
        List<SyntheticUser> users = generator.generate(10, 42L);

        assertThat(users).hasSize(10);
        assertThat(users).extracting(SyntheticUser::id).containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
    }

    @Test
    void isDeterministicForSameSeed() {
        List<SyntheticUser> first = generator.generate(100, 42L);
        List<SyntheticUser> second = generator.generate(100, 42L);
        List<SyntheticUser> otherSeed = generator.generate(100, 7L);

        assertThat(first).isEqualTo(second);
        assertThat(first).isNotEqualTo(otherSeed);
    }

    @Test
    void rejectsNegativeCount() {
        assertThatThrownBy(() -> generator.generate(-1, 42L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void allAttributesConformToTagCatalog() {
        List<SyntheticUser> users = generator.generate(2_000, 42L);

        for (SyntheticUser user : users) {
            Map<String, Object> attributes = user.attributes();
            assertThat(attributes).hasSize(TagCatalog.all().size());
            for (Map.Entry<String, Object> entry : attributes.entrySet()) {
                TagDefinition tag = TagCatalog.find(entry.getKey()).orElseThrow();
                Object value = entry.getValue();
                switch (tag.type()) {
                    case ENUM -> assertThat(tag.allowedValues()).contains((String) value);
                    case BOOLEAN -> assertThat(value).isInstanceOf(Boolean.class);
                    case NUMBER -> assertThat(((Number) value).doubleValue())
                            .isBetween(tag.min(), tag.max());
                    case STRING_SET -> {
                        assertThat(value).isInstanceOf(Collection.class);
                        @SuppressWarnings("unchecked")
                        Collection<String> set = (Collection<String>) value;
                        assertThat(tag.allowedValues()).containsAll(set);
                    }
                }
            }
        }
    }

    @Test
    void distributionIsReasonable() {
        int count = 20_000;
        List<SyntheticUser> users = generator.generate(count, 42L);

        long female = users.stream().filter(u -> u.gender().equals("F")).count();
        long shanghai = users.stream().filter(u -> u.city().equals("上海")).count();
        long optedOut = users.stream().filter(SyntheticUser::marketingOptOut).count();

        assertThat((double) female / count).isBetween(0.48, 0.60);
        assertThat((double) shanghai / count).isBetween(0.08, 0.16);
        assertThat((double) optedOut / count).isBetween(0.05, 0.11);
    }
}
