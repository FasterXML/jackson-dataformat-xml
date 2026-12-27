package tools.jackson.dataformat.xml.misc;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.annotation.JsonTypeInfo;

import tools.jackson.databind.exc.InvalidTypeIdException;

import tools.jackson.dataformat.xml.XmlMapper;
import tools.jackson.dataformat.xml.XmlTestUtil;
import tools.jackson.dataformat.xml.misc.subpackage.MinimalClassSubInSubPackage;

import static org.junit.jupiter.api.Assertions.*;

// For [databind#4983], [databind#6719]: package prefix for `Id.MINIMAL_CLASS` needs
// to come from the type that has `@JsonTypeInfo`, not from declared (sub)type
public class MinimalClassSubPackageTest extends XmlTestUtil
{
    @JsonTypeInfo(use = JsonTypeInfo.Id.MINIMAL_CLASS)
    public static abstract class SuperType { }

    private final XmlMapper MAPPER = newMapper();

    @Test
    public void roundTripViaSuperType() throws Exception
    {
        MinimalClassSubInSubPackage input = new MinimalClassSubInSubPackage();
        input.c = 3;
        // Root type is the subtype here, but type id must be relative to `SuperType`
        String xml = MAPPER.writeValueAsString(input);
        assertTrue(xml.contains("\".subpackage.MinimalClassSubInSubPackage\""),
                "Unexpected type id in: "+xml);

        SuperType result = MAPPER.readValue(xml, SuperType.class);
        assertEquals(3, assertInstanceOf(MinimalClassSubInSubPackage.class, result).c);
    }

    @Test
    public void roundTripViaDeclaredSubtype() throws Exception
    {
        MinimalClassSubInSubPackage input = new MinimalClassSubInSubPackage();
        input.c = 4;
        String xml = MAPPER.writerFor(SuperType.class).writeValueAsString(input);
        assertEquals(4, MAPPER.readValue(xml, MinimalClassSubInSubPackage.class).c);
    }

    // Type ids still need to be resolved against declared type, not annotated super type
    @Test
    public void typeIdResolvedAgainstDeclaredType() throws Exception
    {
        String xml = MAPPER.writeValueAsString(new MinimalClassSubInSubPackage())
                .replace(".subpackage.MinimalClassSubInSubPackage", ".NoSuchType");
        InvalidTypeIdException e = assertThrows(InvalidTypeIdException.class,
                () -> MAPPER.readValue(xml, MinimalClassSubInSubPackage.class));
        assertEquals(MinimalClassSubInSubPackage.class, e.getBaseType().getRawClass());
    }
}
