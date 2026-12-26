package tools.jackson.dataformat.xml.ser;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.dataformat.xml.XmlMapper;
import tools.jackson.dataformat.xml.XmlTestUtil;
import tools.jackson.dataformat.xml.annotation.JacksonXmlElementWrapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class SingleReadPropertyTest extends XmlTestUtil
{
    static class Message {
        private final Object first;
        int reads;

        Message(Object first) {
            this.first = first;
        }

        public Object getValue() {
            return ++reads == 1 ? first : "second";
        }
    }

    static class Report {
        int reads;

        @JacksonXmlElementWrapper(useWrapping = false)
        public List<String> getRow() {
            return List.of(++reads == 1 ? "first" : "second", "last");
        }
    }

    private final XmlMapper MAPPER = newMapper();

    @Test
    public void scalarAsObject() {
        Message bean = new Message("first");
        assertEquals("<Message><value>first</value></Message>", MAPPER.writeValueAsString(bean));
        assertEquals(1, bean.reads);
    }

    @Test
    public void nullAsObject() {
        Message bean = new Message(null);
        assertEquals("<Message><value xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\""
                + " xsi:nil=\"true\"/></Message>", MAPPER.writeValueAsString(bean));
        assertEquals(1, bean.reads);
    }

    @Test
    public void suppressedNullAsObject() {
        XmlMapper mapper = mapperBuilder()
                .changeDefaultPropertyInclusion(incl -> incl.withValueInclusion(JsonInclude.Include.NON_NULL))
                .build();
        Message bean = new Message(null);
        assertEquals("<Message/>", mapper.writeValueAsString(bean));
        assertEquals(1, bean.reads);
    }

    @Test
    public void listAsObject() {
        Message bean = new Message(List.of("a", "b"));
        assertEquals("<Message><value><value>a</value><value>b</value></value></Message>",
                MAPPER.writeValueAsString(bean));
        assertEquals(1, bean.reads);
    }

    @Test
    public void unwrappedList() {
        Report bean = new Report();
        assertEquals("<Report><row>first</row><row>last</row></Report>", MAPPER.writeValueAsString(bean));
        assertEquals(1, bean.reads);
    }
}
