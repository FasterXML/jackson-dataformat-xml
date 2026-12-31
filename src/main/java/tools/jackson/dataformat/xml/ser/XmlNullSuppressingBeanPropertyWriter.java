package tools.jackson.dataformat.xml.ser;

import com.fasterxml.jackson.annotation.JsonApplyView;

import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.ser.BeanPropertyWriter;
import tools.jackson.databind.ser.impl.PropertySerializerMap;

/**
 * Property writer sub-class used for unwrapped (no wrapper element) Collection/array
 * properties. It suppresses output of {@code null} values entirely, so that a null
 * collection is simply omitted -- consistent with the wrapped-collection case handled
 * by {@link XmlBeanPropertyWriter} (which also omits null collections).
 *<p>
 * Without this, an unwrapped null collection would be written via the standard null
 * handling as an {@code xsi:nil} element (when {@code WRITE_NULLS_AS_XSI_NIL} is enabled,
 * which it is by default in 3.x). That output is indistinguishable, on read, from a
 * collection containing a single null element (see [dataformat-xml#871]), so for null
 * collections we omit the element instead.
 *
 * @since 3.2.1
 */
public class XmlNullSuppressingBeanPropertyWriter
    extends BeanPropertyWriter
{
    public XmlNullSuppressingBeanPropertyWriter(BeanPropertyWriter wrapped)
    {
        super(wrapped);
    }

    @Override
    public void serializeAsProperty(Object bean, JsonGenerator g, SerializationContext ctxt)
        throws Exception
    {
        // [dataformat-xml#627]/[dataformat-xml#871]: omit a null unwrapped collection
        // (rather than writing it as an `xsi:nil` element), matching wrapped behavior.
        Object value = get(bean);
        if (value == null) {
            return;
        }
        // [dataformat-xml#954]: serialize the value already read above;
        // delegating to super would call the getter a second time. This mirrors
        // BeanPropertyWriter.serializeAsProperty() for a non-null value; keep
        // in sync with the databind implementation.
        ValueSerializer<Object> ser = _serializer;
        if (ser == null) {
            Class<?> cls = value.getClass();
            PropertySerializerMap map = _dynamicSerializers;
            ser = map.serializerFor(cls);
            if (ser == null) {
                ser = _findAndAddDynamic(map, cls, ctxt);
            }
        }
        if (_suppressableValue != null) {
            if (MARKER_FOR_EMPTY == _suppressableValue) {
                if (ser.isEmpty(ctxt, value)) {
                    return;
                }
            } else if (_suppressableValue.equals(value)) {
                return;
            }
        }
        if (value == bean) {
            if (_handleSelfReference(bean, g, ctxt, ser)) {
                return;
            }
        }
        g.writeName(_name);
        if (_applyView == null) {
            _serialize(value, g, ctxt, ser);
        } else {
            final ValueSerializer<Object> actualSer = ser;
            ctxt.withActiveView(_applyView != JsonApplyView.NONE.class ? _applyView : null,
                    () -> _serialize(value, g, ctxt, actualSer));
        }
    }

    // NOTE: intentionally do NOT override `serializeAsElement()` (used for Array/tabular
    // shape, e.g. `@JsonFormat(shape = ARRAY)`): there, null entries are positional and
    // must be written (as `null`), not suppressed -- otherwise following entries would
    // shift. Only the Object-shape `serializeAsProperty()` path suppresses nulls here.
}
