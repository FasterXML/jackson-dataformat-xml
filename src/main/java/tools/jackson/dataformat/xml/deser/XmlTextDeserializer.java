package tools.jackson.dataformat.xml.deser;

import tools.jackson.core.*;
import tools.jackson.databind.*;
import tools.jackson.databind.deser.*;
import tools.jackson.databind.deser.bean.BeanDeserializerBase;
import tools.jackson.databind.deser.std.DelegatingDeserializer;
import tools.jackson.databind.jsontype.TypeDeserializer;
import tools.jackson.databind.util.NameTransformer;
import tools.jackson.databind.util.TokenBuffer;

/**
 * Delegating deserializer that is used in the special cases where
 * we may sometimes see a "plain" String value but need to map it
 * as if it was a property of POJO. The impedance is introduced by
 * heuristic conversion from XML events into rough JSON equivalents;
 * and this is one work-around that can only be done after the fact.
 */
public class XmlTextDeserializer
    extends DelegatingDeserializer
{
    /**
     * Property index of the "XML text property"; needed for finding actual
     * property instance after resolution and contextualization: instance
     * may change, but index will remain constant.
     */
    protected final int _xmlTextPropertyIndex;

    /**
     * Actual property that is indicated to be of type "XML Text" (and
     * is the only element-valued property)
     */
    protected final SettableBeanProperty _xmlTextProperty;

    protected final ValueInstantiator _valueInstantiator;

    /*
    /**********************************************************************
    /* Construction
    /**********************************************************************
     */

    /**
     * @deprecated Since 3.2; no longer used internally. Use
     *   {@link #XmlTextDeserializer(ValueDeserializer, BeanDeserializerBase, int)}
     *   so the deserializer can compose with {@link WrapperHandlingDeserializer}.
     */
    @Deprecated
    public XmlTextDeserializer(BeanDeserializerBase delegate, SettableBeanProperty prop)
    {
        super(delegate);
        _xmlTextProperty = prop;
        _xmlTextPropertyIndex = prop.getPropertyIndex();
        _valueInstantiator = delegate.getValueInstantiator();
    }

    /**
     * @deprecated Since 3.2; no longer used internally. Use
     *   {@link #XmlTextDeserializer(ValueDeserializer, BeanDeserializerBase, int)}
     *   so the deserializer can compose with {@link WrapperHandlingDeserializer}.
     */
    @Deprecated
    public XmlTextDeserializer(BeanDeserializerBase delegate, int textPropIndex)
    {
        super(delegate);
        _xmlTextPropertyIndex = textPropIndex;
        _valueInstantiator = delegate.getValueInstantiator();
        _xmlTextProperty = delegate.findProperty(textPropIndex);
    }

    /**
     * Constructor that allows {@code delegate} to be any {@link ValueDeserializer}
     * that (transitively) wraps a {@link BeanDeserializerBase}; used to compose
     * with {@link WrapperHandlingDeserializer} when the bean has both
     * {@code @JacksonXmlText} and unwrapped collection properties.
     *
     * @since 3.2
     */
    public XmlTextDeserializer(ValueDeserializer<?> delegate,
            BeanDeserializerBase inner, int textPropIndex)
    {
        super(delegate);
        _xmlTextPropertyIndex = textPropIndex;
        _valueInstantiator = inner.getValueInstantiator();
        _xmlTextProperty = inner.findProperty(textPropIndex);
    }
    
    /*
    /**********************************************************************
    /* Abstract method implementations
    /**********************************************************************
     */

    @Override
    protected ValueDeserializer<?> newDelegatingInstance(ValueDeserializer<?> newDelegatee0) {
        if (!(_innermostDeserializer(newDelegatee0) instanceof BeanDeserializerBase inner)) {
            throw new IllegalArgumentException("Cannot change delegate to be of type "
                    +newDelegatee0.getClass().getName());
        }
        return new XmlTextDeserializer(newDelegatee0, inner, _xmlTextPropertyIndex);
    }

    @Override
    public ValueDeserializer<Object> unwrappingDeserializer(DeserializationContext ctxt,
            NameTransformer unwrapper)
    {
        // No text property if it was filtered out. And databind checks for `NOP` by identity
        if (_xmlTextProperty == null || unwrapper == NameTransformer.NOP) {
            return super.unwrappingDeserializer(ctxt, unwrapper);
        }
        // Parser exposes text with a fixed name: must not add prefix or suffix to it
        final String textName = _xmlTextProperty.getName();
        return super.unwrappingDeserializer(ctxt, new NameTransformer() {
            @Override
            public String transform(String name) {
                return textName.equals(name) ? name : unwrapper.transform(name);
            }

            @Override
            public String reverse(String transformed) {
                return textName.equals(transformed) ? transformed : unwrapper.reverse(transformed);
            }
        });
    }

    @Override
    public ValueDeserializer<?> createContextual(DeserializationContext ctxt,
            BeanProperty property)
    {
        // 15-Nov-2017, tatu: Important -- MUST contextualize thing we delegate to
        JavaType vt = ctxt.constructType(_delegatee.handledType());
        ValueDeserializer<?> del = ctxt.handleSecondaryContextualization(_delegatee,
                property, vt);
        // Delegate may be a BeanDeserializerBase directly, or a DelegatingDeserializer
        // (e.g. WrapperHandlingDeserializer) that (transitively) wraps one.
        BeanDeserializerBase inner = _findBeanDeserializer(ctxt, del, vt);
        return new XmlTextDeserializer(del, inner, _xmlTextPropertyIndex);
    }

    /*
    /**********************************************************************
    /* Overridden deserialization methods
    /**********************************************************************
     */

    @Override
    public Object deserialize(JsonParser p, DeserializationContext ctxt)
        throws JacksonException
    {
        if (p.currentToken() == JsonToken.VALUE_STRING) {
            if (_valueInstantiator.canCreateUsingDefault()) {
                Object bean = _valueInstantiator.createUsingDefault(ctxt);
                _xmlTextProperty.deserializeAndSet(p, ctxt, bean);
                return bean;
            }
            // [dataformat-xml#615]: No default constructor (e.g. records);
            // synthesize object tokens so the delegate can use property-based creators
            return _deserializeFromStringViaDelegate(p, ctxt);
        }
        return _delegatee.deserialize(p,  ctxt);
    }

    @SuppressWarnings("unchecked")
    @Override
    public Object deserialize(JsonParser p, DeserializationContext ctxt, Object bean)
        throws JacksonException
    {
        if (p.currentToken() == JsonToken.VALUE_STRING) {
            _xmlTextProperty.deserializeAndSet(p, ctxt, bean);
            return bean;
        }
        return ((ValueDeserializer<Object>)_delegatee).deserialize(p, ctxt, bean);
    }

    @Override
    public Object deserializeWithType(JsonParser p, DeserializationContext ctxt,
            TypeDeserializer typeDeserializer)
        throws JacksonException
    {
        return _delegatee.deserializeWithType(p, ctxt, typeDeserializer);
    }
    
    /*
    /**********************************************************************
    /* Internal methods
    /**********************************************************************
     */

    private static BeanDeserializerBase _findBeanDeserializer(DeserializationContext ctxt,
            ValueDeserializer<?> deser, JavaType type)
    {
        ValueDeserializer<?> d = _innermostDeserializer(deser);
        if (d instanceof BeanDeserializerBase bdb) {
            return bdb;
        }
        return ctxt.reportBadDefinition(type,
                "Can not find BeanDeserializerBase in delegate chain; innermost: "
                        + (d == null ? "null" : d.getClass().getName()));
    }

    private static ValueDeserializer<?> _innermostDeserializer(ValueDeserializer<?> deser)
    {
        ValueDeserializer<?> d = deser;
        while (d instanceof DelegatingDeserializer dd) {
            d = dd.getDelegatee();
        }
        return d;
    }

    /**
     * [dataformat-xml#615]: When the parser sees a bare VALUE_STRING but the type
     * has no default constructor (e.g. Java records), wrap the text value as
     * {@code { "": "text" }} so the delegate can use its property-based creator.
     *
     * @since 3.2
     */
    private Object _deserializeFromStringViaDelegate(JsonParser p,
            DeserializationContext ctxt)
        throws JacksonException
    {
        try (TokenBuffer tb = ctxt.bufferForInputBuffering(p)) {
            tb.writeStartObject();
            tb.writeName(_xmlTextProperty.getName());
            tb.writeString(p.getString());
            tb.writeEndObject();
            try (JsonParser syntheticParser = tb.asParserOnFirstToken(ctxt, p)) {
                return _delegatee.deserialize(syntheticParser, ctxt);
            }
        }
    }
}
