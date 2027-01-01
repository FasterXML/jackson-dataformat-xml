package tools.jackson.dataformat.xml.deser;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.annotation.JsonIncludeProperties;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.dataformat.xml.XmlTestUtil;
import tools.jackson.dataformat.xml.annotation.*;

import static org.junit.jupiter.api.Assertions.*;

// `@JacksonXmlText` within `@JsonUnwrapped` property
public class XmlTextWithJsonUnwrappedTest extends XmlTestUtil
{
    static class Text {
        @JacksonXmlProperty(isAttribute = true)
        public String lang;
        @JacksonXmlText
        public String text;
    }

    static class WithAttribute {
        @JacksonXmlProperty(isAttribute = true)
        public int id;
        @JsonUnwrapped
        public Text content;
    }

    @JsonPropertyOrder({ "content", "id" })
    static class WithElement {
        @JsonUnwrapped
        public Text content;
        public int id;
    }

    static class WithPrefix {
        @JacksonXmlProperty(isAttribute = true)
        public int id;
        @JsonUnwrapped(prefix = "p_")
        public Text content;
    }

    @JsonPropertyOrder({ "text", "item" })
    static class TextAndList {
        @JacksonXmlText
        public String text;
        @JacksonXmlElementWrapper(useWrapping = false)
        public List<String> item;
    }

    static class WithTextAndList {
        @JacksonXmlProperty(isAttribute = true)
        public int id;
        @JsonUnwrapped
        public TextAndList content;
    }

    record TextRecord(@JacksonXmlProperty(isAttribute = true) String lang,
            @JacksonXmlText String text) { }

    static class WithRecord {
        @JacksonXmlProperty(isAttribute = true)
        public int id;
        @JsonUnwrapped
        public TextRecord content;
    }

    static class RecordWithPrefix {
        @JacksonXmlProperty(isAttribute = true)
        public int id;
        @JsonUnwrapped(prefix = "p_")
        public TextRecord content;
    }

    static class NestedPrefix {
        @JsonUnwrapped(prefix = "o_")
        public WithPrefix outer;
    }

    static class WithoutText {
        @JacksonXmlProperty(isAttribute = true)
        public int id;
        @JsonUnwrapped(prefix = "p_")
        @JsonIncludeProperties("lang")
        public Text content;
    }

    // Properties are resolved in alphabetic order: "link" must come before "name"
    static class CycleA {
        @JsonUnwrapped
        public CycleB link;
        public String nameA;
        @JacksonXmlText
        public String text;
    }

    static class CycleB {
        @JsonUnwrapped
        public CycleA link;
        public String nameB;
        @JacksonXmlText
        public String text;
    }

    private final ObjectMapper MAPPER = newMapper();

    @Test
    void textWithAttributes() {
        String xml = "<WithAttribute id=\"1\" lang=\"en\">hi</WithAttribute>";
        WithAttribute result = MAPPER.readValue(xml, WithAttribute.class);
        assertEquals(1, result.id);
        assertEquals("en", result.content.lang);
        assertEquals("hi", result.content.text);
        assertEquals(xml, MAPPER.writeValueAsString(result));
    }

    @Test
    void textWithElement() {
        String xml = "<WithElement lang=\"en\">hi<id>1</id></WithElement>";
        WithElement result = MAPPER.readValue(xml, WithElement.class);
        assertEquals(1, result.id);
        assertEquals("en", result.content.lang);
        assertEquals("hi", result.content.text);
        assertEquals(xml, MAPPER.writeValueAsString(result));
    }

    @Test
    void textWithPrefix() {
        String xml = "<WithPrefix id=\"1\" p_lang=\"en\">hi</WithPrefix>";
        WithPrefix result = MAPPER.readValue(xml, WithPrefix.class);
        assertEquals("en", result.content.lang);
        assertEquals("hi", result.content.text);
        assertEquals(xml, MAPPER.writeValueAsString(result));
    }

    @Test
    void textWithUnwrappedList() {
        String xml = "<WithTextAndList id=\"1\">hi<item>a</item><item>b</item></WithTextAndList>";
        WithTextAndList result = MAPPER.readValue(xml, WithTextAndList.class);
        assertEquals(1, result.id);
        assertEquals("hi", result.content.text);
        assertEquals(List.of("a", "b"), result.content.item);
        assertEquals(xml, MAPPER.writeValueAsString(result));
    }

    @Test
    void textNotIncluded() {
        WithoutText result = MAPPER.readValue("<WithoutText id=\"1\" p_lang=\"en\"/>",
                WithoutText.class);
        assertEquals(1, result.id);
        assertEquals("en", result.content.lang);
        assertNull(result.content.text);
    }

    @Test
    void textInTypesThatUnwrapEachOther() {
        ObjectMapper mapper = newMapper();
        assertEquals("x", mapper.readValue("<CycleA><nameA>x</nameA></CycleA>",
                CycleA.class).nameA);
        CycleB result = mapper.readValue("<CycleB><nameB>x</nameB><nameA>y</nameA></CycleB>",
                CycleB.class);
        assertEquals("x", result.nameB);
        assertEquals("y", result.link.nameA);
    }

    @Test
    void textInRecord() {
        String xml = "<WithRecord id=\"1\" lang=\"en\">hi</WithRecord>";
        WithRecord result = MAPPER.readValue(xml, WithRecord.class);
        assertEquals(1, result.id);
        assertEquals(new TextRecord("en", "hi"), result.content);
        assertEquals(xml, MAPPER.writeValueAsString(result));
    }

    @Test
    void textInRecordWithPrefix() {
        String xml = "<RecordWithPrefix id=\"1\" p_lang=\"en\">hi</RecordWithPrefix>";
        RecordWithPrefix result = MAPPER.readValue(xml, RecordWithPrefix.class);
        assertEquals(new TextRecord("en", "hi"), result.content);
        assertEquals(xml, MAPPER.writeValueAsString(result));
    }

    @Test
    void textWithNestedPrefix() {
        String xml = "<NestedPrefix o_id=\"1\" o_p_lang=\"en\">hi</NestedPrefix>";
        NestedPrefix result = MAPPER.readValue(xml, NestedPrefix.class);
        assertEquals(1, result.outer.id);
        assertEquals("en", result.outer.content.lang);
        assertEquals("hi", result.outer.content.text);
        assertEquals(xml, MAPPER.writeValueAsString(result));
    }
}
