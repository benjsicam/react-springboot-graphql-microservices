package io.github.benjsicam.blog.gateway.query;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.benjsicam.blog.gateway.graphql.ApiException;
import io.github.benjsicam.blog.proto.commons.Query;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QueriesTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void scopingConditionsAreCombinedWithTheClientsFilter() {
        Query query = Queries.findMany(args(null, null, null, null),
                Map.of("published", true),
                Queries.search("title", "Hello"),
                Map.of("OR", List.of(Map.of("published", false))));

        // Compared as JSON: the order of an object's fields does not matter
        assertThat(JSON.readTree(query.getWhere())).isEqualTo(JSON.readTree("""
                {"AND": [
                  {"published": true},
                  {"title": {"contains": "Hello", "mode": "insensitive"}},
                  {"OR": [{"published": false}]}
                ]}"""));
    }

    @Test
    void emptyConditionsAreLeftOut() {
        assertThat(Queries.filter(Queries.search("name", ""), null).getWhere()).isEmpty();
        assertThat(Queries.filter(null, Map.of("id", "1")).getWhere()).isEqualTo("{\"id\":\"1\"}");
    }

    @Test
    void anOrderByObjectBecomesOneObjectPerField() {
        Map<String, Object> order = new LinkedHashMap<>();
        order.put("name", "asc");
        order.put("age", "desc");

        assertThat(Queries.orderBy(List.of(order))).isEqualTo("[{\"name\":\"asc\"},{\"age\":\"desc\"}]");
        assertThat(Queries.orderBy(null)).isNull();
    }

    @Test
    void pagesGoForwardOrBackward() {
        Query forward = Queries.findMany(args(10, null, null, "c1"));
        Query backward = Queries.findMany(args(null, 5, "c9", null));

        assertThat(forward.getTake()).isEqualTo(10);
        assertThat(forward.getAfter()).isEqualTo("c1");
        assertThat(backward.getTake()).isEqualTo(5);
        assertThat(backward.getBefore()).isEqualTo("c9");
    }

    @Test
    void pageArgumentsThatCannotBeHonouredAreRefused() {
        assertThatThrownBy(() -> Queries.findMany(args(101, null, null, null)))
                .isInstanceOf(ApiException.class).hasMessage("first and last must be between 1 and 100.");
        assertThatThrownBy(() -> Queries.findMany(args(0, null, null, null))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> Queries.findMany(args(10, 10, "c9", null))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> Queries.findMany(args(null, 10, null, null))).isInstanceOf(ApiException.class);
    }

    private static ConnectionArgs args(Integer first, Integer last, String before, String after) {
        return new ConnectionArgs(null, null, null, first, last, before, after);
    }
}
