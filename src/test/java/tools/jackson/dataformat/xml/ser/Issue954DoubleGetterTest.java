package tools.jackson.dataformat.xml.ser;

import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.dataformat.xml.XmlMapper;
import tools.jackson.dataformat.xml.XmlTestUtil;
import tools.jackson.dataformat.xml.annotation.JacksonXmlElementWrapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

// [dataformat-xml#954]: serializing a property must read its getter only once,
// even when the writer first inspects the value to decide on wrapping/nulls.
public class Issue954DoubleGetterTest extends XmlTestUtil
{
    static class Invoice {
        int reads;

        public Object getStatus() {
            return ++reads == 1 ? "approved" : "changed";
        }
    }

    static class Report {
        int reads;

        @JacksonXmlElementWrapper(useWrapping = false)
        public List<String> getRows() {
            return List.of(++reads == 1 ? "first" : "second");
        }
    }

    static class NullableStatus {
        int reads;

        public Object getStatus() {
            return ++reads == 1 ? null : "changed";
        }
    }

    private final XmlMapper MAPPER = new XmlMapper();

    @Test
    public void testObjectPropertyReadOnce() throws Exception
    {
        Invoice invoice = new Invoice();
        assertEquals("<Invoice><status>approved</status></Invoice>",
                MAPPER.writeValueAsString(invoice));
        assertEquals(1, invoice.reads);
    }

    @Test
    public void testUnwrappedCollectionReadOnce() throws Exception
    {
        Report report = new Report();
        assertEquals("<Report><rows>first</rows></Report>",
                MAPPER.writeValueAsString(report));
        assertEquals(1, report.reads);
    }

    @Test
    public void testNullObjectPropertyReadOnce() throws Exception
    {
        NullableStatus bean = new NullableStatus();
        String xml = MAPPER.writeValueAsString(bean);
        assertEquals(1, bean.reads);
        // First (null) value must be the one written, not the second read
        org.junit.jupiter.api.Assertions.assertFalse(xml.contains("changed"), xml);
    }
}
