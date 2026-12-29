package tools.jackson.dataformat.xml.dos;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import javax.xml.stream.XMLInputFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import tools.jackson.core.*;
import tools.jackson.core.exc.StreamConstraintsException;

import tools.jackson.dataformat.xml.*;

import static org.junit.jupiter.api.Assertions.*;

// [dataformat-xml#609]: `XMLStreamReader` reads its source directly, so maximum document
// length is enforced by checking length of fixed buffers up front, and by counting
// what is read from other sources
public class DocumentLength609Test extends XmlTestUtil
{
    // More than what Stax implementations buffer, so that content is still being read
    // after parser has been created
    private final static int MAX_LEN = 50_000;

    // Less than any of the buffers
    private final static int SMALL_MAX_LEN = 100;

    private interface ParserSource {
        JsonParser create(XmlMapper mapper, String doc) throws Exception;
    }

    // Sources with length known up front
    private final Map<String, ParserSource> FIXED_SOURCES = new LinkedHashMap<>();
    {
        FIXED_SOURCES.put("byte[]", (m, doc) -> m.createParser(utf8(doc)));
        FIXED_SOURCES.put("char[]", (m, doc) -> m.createParser(doc.toCharArray()));
        // only the part given is to count
        FIXED_SOURCES.put("byte[] with offset", (m, doc) ->
            m.createParser(utf8("12345" + doc + "67"), 5, utf8(doc).length));
        FIXED_SOURCES.put("char[] with offset", (m, doc) ->
            m.createParser(("12345" + doc + "67").toCharArray(), 5, doc.length()));
    }

    // Sources for which content read is counted
    private final Map<String, ParserSource> COUNTED_SOURCES = new LinkedHashMap<>();
    {
        COUNTED_SOURCES.put("InputStream", (m, doc) ->
            m.createParser(new ByteArrayInputStream(utf8(doc))));
        COUNTED_SOURCES.put("Reader", (m, doc) -> m.createParser(new StringReader(doc)));
        COUNTED_SOURCES.put("String", (m, doc) -> m.createParser(doc));
    }

    private final Map<String, ParserSource> ALL_SOURCES = new LinkedHashMap<>();
    {
        ALL_SOURCES.putAll(FIXED_SOURCES);
        ALL_SOURCES.putAll(COUNTED_SOURCES);
    }

    // Exactly as long as allowed: must be readable
    @Test
    public void documentOfMaxLength() throws Exception
    {
        for (int maxLen : new int[] { SMALL_MAX_LEN, MAX_LEN }) {
            final String doc = docOfLength(maxLen);
            for (XmlMapper mapper : mappers(maxLen)) {
                for (Map.Entry<String, ParserSource> entry : ALL_SOURCES.entrySet()) {
                    try (JsonParser p = entry.getValue().create(mapper, doc)) {
                        assertTrue(readAll(p) > 0, entry.getKey());
                    }
                }
            }
        }
    }

    @Test
    public void documentOverMaxLength() throws Exception
    {
        for (int maxLen : new int[] { SMALL_MAX_LEN, MAX_LEN }) {
            final String doc = docOfLength(maxLen + 1);
            for (XmlMapper mapper : mappers(maxLen)) {
                for (Map.Entry<String, ParserSource> entry : ALL_SOURCES.entrySet()) {
                    verifyTooLong(entry.getKey(), maxLen, () -> {
                        try (JsonParser p = entry.getValue().create(mapper, doc)) {
                            readAll(p);
                        }
                    });
                }
            }
        }
    }

    @Test
    public void documentOverMaxLengthDatabind() throws Exception
    {
        final String doc = docOfLength(MAX_LEN + 1);
        for (XmlMapper mapper : mappers(MAX_LEN)) {
            verifyTooLong("String", MAX_LEN, () -> mapper.readTree(doc));
            verifyTooLong("Reader", MAX_LEN, () -> mapper.readValue(new StringReader(doc), Map.class));
            verifyTooLong("InputStream", MAX_LEN,
                    () -> mapper.readValue(new ByteArrayInputStream(utf8(doc)), Map.class));
            verifyTooLong("byte[]", MAX_LEN, () -> mapper.readValue(utf8(doc), Map.class));
        }
    }

    // Woodstox starts by reading as much as fits in its buffer: limit lower than that has
    // to be checked right after reading, before any of the content is exposed
    @Test
    public void shortDocumentOverMaxLength() throws Exception
    {
        final XmlMapper mapper = mapper(XmlFactory.builder(), SMALL_MAX_LEN);
        final String doc = docOfLength(2 * SMALL_MAX_LEN);
        for (Map.Entry<String, ParserSource> entry : ALL_SOURCES.entrySet()) {
            verifyTooLong(entry.getKey(), SMALL_MAX_LEN, () -> entry.getValue().create(mapper, doc));
        }
    }

    // Length is exceeded before root element: found when creating the parser
    @Test
    public void maxLengthExceededBeforeRootElement() throws Exception
    {
        final String doc = "<!--" + "x".repeat(2 * MAX_LEN) + "--><root><a>1</a></root>";
        for (XmlMapper mapper : mappers(MAX_LEN)) {
            for (Map.Entry<String, ParserSource> entry : ALL_SOURCES.entrySet()) {
                verifyTooLong(entry.getKey(), MAX_LEN, () -> entry.getValue().create(mapper, doc));
            }
        }
    }

    // Fixed buffers fail right away; for others, content before the limit is readable
    @Test
    public void maxLengthExceededWhileReading() throws Exception
    {
        final String doc = docOfLength(4 * MAX_LEN);
        for (XmlMapper mapper : mappers(MAX_LEN)) {
            for (Map.Entry<String, ParserSource> entry : FIXED_SOURCES.entrySet()) {
                verifyTooLong(entry.getKey(), MAX_LEN, () -> entry.getValue().create(mapper, doc));
            }
            for (Map.Entry<String, ParserSource> entry : COUNTED_SOURCES.entrySet()) {
                try (JsonParser p = entry.getValue().create(mapper, doc)) {
                    assertToken(JsonToken.START_OBJECT, p.nextToken());
                    for (int i = 0; i < 1000; ++i) {
                        assertNotNull(p.nextToken(), entry.getKey());
                    }
                    verifyTooLong(entry.getKey(), MAX_LEN, () -> readAll(p));
                }
            }
        }
    }

    @Test
    public void fileOverMaxLength(@TempDir Path tempDir) throws Exception
    {
        final XmlMapper mapper = mapper(XmlFactory.builder(), MAX_LEN);
        final Path path = tempDir.resolve("doc.xml");

        Files.write(path, utf8(docOfLength(MAX_LEN)));
        try (JsonParser p = mapper.createParser(path)) {
            assertTrue(readAll(p) > 1000);
        }

        Files.write(path, utf8(docOfLength(MAX_LEN + 1)));
        verifyTooLong("Path", MAX_LEN, () -> mapper.readTree(path));
        verifyTooLong("File", MAX_LEN, () -> mapper.readTree(path.toFile()));
    }

    // Bytes are counted for binary sources, characters for textual ones
    @Test
    public void lengthInInputUnits() throws Exception
    {
        // 1 character, 2 bytes in UTF-8
        final String eAcute = Character.toString(0xE9);
        final String doc = "<root>" + eAcute.repeat(MAX_LEN - 100) + "</root>";
        final Set<String> textual = Set.of("Reader", "String", "char[]", "char[] with offset");
        for (XmlMapper mapper : mappers(MAX_LEN)) {
            for (Map.Entry<String, ParserSource> entry : ALL_SOURCES.entrySet()) {
                Executable read = () -> {
                    try (JsonParser p = entry.getValue().create(mapper, doc)) {
                        readAll(p);
                    }
                };
                if (textual.contains(entry.getKey())) {
                    assertDoesNotThrow(read, entry.getKey());
                } else {
                    verifyTooLong(entry.getKey(), MAX_LEN, read);
                }
            }
        }
    }

    // No limit by default
    @Test
    public void noMaxLength() throws Exception
    {
        final String doc = docOfLength(4 * MAX_LEN);
        for (XmlMapper mapper : mappers(-1)) {
            for (Map.Entry<String, ParserSource> entry : ALL_SOURCES.entrySet()) {
                try (JsonParser p = entry.getValue().create(mapper, doc)) {
                    assertTrue(readAll(p) > 1000, entry.getKey());
                }
            }
        }
    }

    /*
    /**********************************************************************
    /* Helper methods
    /**********************************************************************
     */

    // Both Woodstox (default) and Stax implementation JDK bundles (not Stax2)
    private static List<XmlMapper> mappers(int maxLen) {
        return List.of(
                mapper(XmlFactory.builder(), maxLen),
                mapper(XmlFactory.builder()
                        .xmlInputFactory(XMLInputFactory.newDefaultFactory()), maxLen));
    }

    private static XmlMapper mapper(XmlFactoryBuilder b, int maxLen) {
        return mapperBuilder(b.streamReadConstraints(StreamReadConstraints.builder()
                        .maxDocumentLength(maxLen)
                        .build())
                .build()).build();
    }

    private static String docOfLength(int length) {
        final String end = "</root>";
        StringBuilder sb = new StringBuilder(length).append("<root>");
        while (sb.length() + 20 + end.length() < length) {
            sb.append("<a>abc</a>");
        }
        return sb.append(" ".repeat(length - end.length() - sb.length()))
                .append(end).toString();
    }

    private static byte[] utf8(String doc) {
        return doc.getBytes(StandardCharsets.UTF_8);
    }

    private static int readAll(JsonParser p) {
        int count = 0;
        while (p.nextToken() != null) {
            ++count;
        }
        return count;
    }

    private void verifyTooLong(String desc, int maxLen, Executable action)
    {
        StreamConstraintsException e = assertThrows(StreamConstraintsException.class, action, desc);
        verifyException(e, "Document length (");
        verifyException(e, "exceeds the maximum allowed ("+maxLen+",");
    }
}
