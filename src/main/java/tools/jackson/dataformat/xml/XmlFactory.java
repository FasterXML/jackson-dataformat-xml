package tools.jackson.dataformat.xml;

import java.io.*;

import javax.xml.stream.*;

import org.codehaus.stax2.XMLInputFactory2;
import org.codehaus.stax2.io.Stax2ByteArraySource;
import org.codehaus.stax2.io.Stax2CharArraySource;

import tools.jackson.core.*;
import tools.jackson.core.base.TextualTSFactory;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.core.exc.StreamWriteException;
import tools.jackson.core.io.IOContext;

import tools.jackson.databind.util.ClassUtil;

import tools.jackson.dataformat.xml.deser.FromXmlParser;
import tools.jackson.dataformat.xml.ser.ToXmlGenerator;
import tools.jackson.dataformat.xml.util.StaxUtil;

/**
* Factory used for constructing {@link FromXmlParser} and {@link ToXmlGenerator}
* instances.
*<p>
* Implements {@link TokenStreamFactory} since interface for constructing XML backed
* parsers and generators is quite similar to dealing with JSON.
* 
* @author Tatu Saloranta (tatu.saloranta@iki.fi)
*/
public class XmlFactory
    extends TextualTSFactory
    implements java.io.Serializable
{
    private static final long serialVersionUID = 2; // 3.0

    /**
     * Name used to identify XML format
     * (and returned by {@link #getFormatName()}
     */
    public final static String FORMAT_NAME_XML = "XML";

    /**
     * Bitfield (set of flags) of all parser features that are enabled
     * by default.
     */
    protected final static int DEFAULT_XML_READ_FEATURE_FLAGS = XmlReadFeature.collectDefaults();

    /**
     * Bitfield (set of flags) of all generator features that are enabled
     * by default.
     */
    protected final static int DEFAULT_XML_WRITE_FEATURE_FLAGS = XmlWriteFeature.collectDefaults();

    /*
    /**********************************************************************
    /* Configuration
    /**********************************************************************
     */

    protected final String _cfgNameForTextElement;

    protected final XmlNameProcessor _nameProcessor;

    // // Transient just because JDK serializability requires some trickery

    protected transient final XMLInputFactory _xmlInputFactory;

    protected transient final XMLOutputFactory _xmlOutputFactory;

    /*
    /**********************************************************************
    /* Factory construction, configuration
    /**********************************************************************
     */

    /**
     * Default constructor used to create factory instances.
     * Creation of a factory instance is a light-weight operation,
     * but it is still a good idea to reuse limited number of
     * factory instances (and quite often just a single instance):
     * factories are used as context for storing some reused
     * processing objects (such as symbol tables parsers use)
     * and this reuse only works within context of a single
     * factory instance.
     */
    public XmlFactory() { this(null, (XMLOutputFactory) null); }

    public XmlFactory(XMLInputFactory xmlIn) {
        this(xmlIn, null);
    }

    public XmlFactory(XMLInputFactory xmlIn, XMLOutputFactory xmlOut) {
        this(DEFAULT_XML_READ_FEATURE_FLAGS, DEFAULT_XML_WRITE_FEATURE_FLAGS,
                xmlIn, xmlOut, XmlNameProcessors.newPassthroughProcessor(),
                FromXmlParser.DEFAULT_UNNAMED_TEXT_PROPERTY);
    }

    protected XmlFactory(int xpFeatures, int xgFeatures,
            XMLInputFactory xmlIn, XMLOutputFactory xmlOut,
            XmlNameProcessor nameProcessor,
            String nameForTextElem)
    {
        super(StreamReadConstraints.defaults(), StreamWriteConstraints.defaults(),
                ErrorReportConfiguration.defaults(),
                xpFeatures, xgFeatures);
        _nameProcessor = nameProcessor;
        _cfgNameForTextElement = nameForTextElem;
        if (xmlIn == null) {
            xmlIn = XmlFactoryBuilder.defaultXmlInputFactory(getClass().getClassLoader());
        }
        if (xmlOut == null) {
            xmlOut = XmlFactoryBuilder.defaultXmlOutputFactory(getClass().getClassLoader());
        }
        _initFactories(xmlIn, xmlOut);
        _xmlInputFactory = xmlIn;
        _xmlOutputFactory = xmlOut;
    }

    /**
     * Constructor used by {@link XmlFactoryBuilder} for instantiation.
     */
    protected XmlFactory(XmlFactoryBuilder b)
    {
        super(b);
        _cfgNameForTextElement = b.nameForTextElement();
        _xmlInputFactory = b.xmlInputFactory();
        _xmlOutputFactory = b.xmlOutputFactory();
        _nameProcessor = b.xmlNameProcessor();
        _initFactories(_xmlInputFactory, _xmlOutputFactory);
    }

    /**
     * Constructor used by {@link XmlFactory#copy()}
     *
     * @param src Factory to make copy of
     */
    protected XmlFactory(XmlFactory src)
    {
        this(src, src._cfgNameForTextElement);
    }

    protected XmlFactory(XmlFactory src, String nameForTextElement)
    {
        super(src);
        _cfgNameForTextElement = nameForTextElement;
        _xmlInputFactory = src._xmlInputFactory;
        _xmlOutputFactory = src._xmlOutputFactory;
        _nameProcessor = src._nameProcessor;
    }
    
    protected void _initFactories(XMLInputFactory xmlIn, XMLOutputFactory xmlOut)
    {
        // [dataformat-xml#326]: Better ensure namespaces get built properly, so:
        xmlOut.setProperty(XMLOutputFactory.IS_REPAIRING_NAMESPACES, Boolean.TRUE);
        // and for parser, force coalescing as well (much simpler to use)
        xmlIn.setProperty(XMLInputFactory.IS_COALESCING, Boolean.TRUE);
    }

    @Override
    public XmlFactoryBuilder rebuild() {
        return new XmlFactoryBuilder(this);
    }

    /**
     * Main factory method to use for constructing {@link XmlFactory} instances with
     * different configuration.
     */
    public static XmlFactoryBuilder builder() {
        return new XmlFactoryBuilder();
    }

    /**
     * The builder returned uses default settings more closely
     * matching the default configs used in Jackson 2.x versions.
     * <p>
     *     This method is still a work in progress and may not yet fully replicate the
     *     default settings of Jackson 2.x.
     * </p>
     */
    public static XmlFactoryBuilder builderWithJackson2Defaults() {
        return builder().configureForJackson2();
    }

    /**
     * Note: compared to base implementation by {@link TokenStreamFactory},
     * here the copy will actually share underlying XML input and
     * output factories, as there is no way to make copies of those.
     */
    @Override
    public XmlFactory copy() {
        return new XmlFactory(this);
    }

    /**
     * Instances are immutable so just return `this`
     */
    @Override
    public TokenStreamFactory snapshot() {
        return this;
    }

    /**
     * "Mutant factory" method used to allow {@code XmlMapper.Builder} to configure
     * name used for text elements, instead of requiring defining it via
     * {@code XmlFactoryBuilder}.
     */
    public XmlFactory withNameForTextElement(String name) {
        if (name == null) {
            name = "";
        }
        if (name.equals(_cfgNameForTextElement)) {
            return this;
        }
        return new XmlFactory(this, name);
    }

    /*
    /**********************************************************************
    /* Serializable overrides
    /**********************************************************************
     */

    // Hiding place for JDK-serialization unthawed factories...
    protected transient String _jdkXmlInFactory;

    // Hiding place for JDK-serialization unthawed factories...
    protected transient String _jdkXmlOutFactory;

    /**
     * Method that we need to override to actually make restoration go
     * through constructors etc.
     */
    protected Object readResolve() {
        if (_jdkXmlInFactory == null) {
            throw new IllegalStateException("No XMLInputFactory class name read during JDK deserialization");
        }
        if (_jdkXmlOutFactory == null) {
            throw new IllegalStateException("No XMLOutputFactory class name read during JDK deserialization");
        }
        final XMLInputFactory inf;
        final XMLOutputFactory outf;
        try {
            // Only the factory class name survives serialization, so we get a bare
            // default instance back: re-apply the entity/DTD hardening the builder
            // would have set, otherwise a securely-built factory comes back with
            // external entity + DTD processing re-enabled (see [dataformat-xml#190], [dataformat-xml#211]).
            inf = XmlFactoryBuilder.secureXmlInputFactory(
                    _staxFactoryForName(XMLInputFactory.class, _jdkXmlInFactory));
            outf = _staxFactoryForName(XMLOutputFactory.class, _jdkXmlOutFactory);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
        // Rebuild via builder (and not constructor that only takes format features)
        // so that settings held by base class -- read/write constraints, error
        // report configuration, stream read/write features, decorators -- are
        // retained instead of being reset to defaults
        return new XmlFactoryBuilder(this)
                .xmlInputFactory(inf)
                .xmlOutputFactory(outf)
                .build();
    }

    // Stax factory class names are read back from a JDK-serialized stream and used
    // to reconstruct the factories. Passing a name straight to
    // `Class.forName(name).getDeclaredConstructor().newInstance()` would load,
    // static-initialize and instantiate whatever class is named before its type is
    // ever checked, so a name that is not actually a Stax factory (from a stream
    // written by a different version or configuration, or otherwise damaged in
    // transit) would still get its static initializer and no-arg constructor run
    // before being rejected. Cheap to avoid, so: load without initializing, confirm
    // the class really is the expected Stax factory type, and only then initialize
    // and construct it. Valid factory class names are unaffected.
    //
    // @since 3.1.7
    private static <T> T _staxFactoryForName(Class<T> expType, String className)
        throws ReflectiveOperationException
    {
        final Class<?> raw = Class.forName(className, false, XmlFactory.class.getClassLoader());
        // NOTE: could just use `Class.asSubclass()` but its `ClassCastException` only
        // names the offending class, not the type we expected; construct our own so
        // that an honest classpath/configuration problem is actually diagnosable
        if (!expType.isAssignableFrom(raw)) {
            throw new ClassCastException(String.format(
                    "Class `%s` (read from JDK-serialized `XmlFactory`) not of expected type `%s`",
                    className, expType.getName()));
        }
        return raw.asSubclass(expType).getDeclaredConstructor().newInstance();
    }

    /**
     * In addition to default serialization, which mostly works, need
     * to handle case of XML factories, hence override.
     */
    private void readObject(ObjectInputStream in)
            throws IOException, ClassNotFoundException
    {
        in.defaultReadObject();
        _jdkXmlInFactory = in.readUTF();
        _jdkXmlOutFactory = in.readUTF();
    }

    /**
     * In addition to default serialization, which mostly works, need
     * to handle case of XML factories, hence override.
     */
    private void writeObject(ObjectOutputStream out) throws IOException {
        out.defaultWriteObject();
        out.writeUTF(_xmlInputFactory.getClass().getName());
        out.writeUTF(_xmlOutputFactory.getClass().getName());
    }

    /*
    /**********************************************************************
    /* Introspection: version, capabilities
    /**********************************************************************
     */

    @Override
    public Version version() {
        return PackageVersion.VERSION;
    }

    @Override
    public boolean canParseAsync() {
        return false;
    }

    /**
     * Since 2.4, we do have actual capability for passing char arrays
     * efficiently, but unfortunately
     * have no working mechanism for recycling buffers. So we have to 
     * admit that can not make efficient use.
     */
    @Override
    public boolean canUseCharArrays() { return false; }

    /*
    /**********************************************************************
    /* Format support
    /**********************************************************************
     */

    /**
     * Method that returns short textual id identifying format
     * this factory supports.
     *<p>
     * Note: sub-classes should override this method; default
     * implementation will return null for all sub-classes
     */
    @Override
    public String getFormatName() {
        return FORMAT_NAME_XML;
    }

    @Override
    public boolean canUseSchema(FormatSchema schema) {
        return false; // no FormatSchema for xml
    }

    @Override
    public Class<XmlReadFeature> getFormatReadFeatureType() {
        return XmlReadFeature.class;
    }

    @Override
    public Class<XmlWriteFeature> getFormatWriteFeatureType() {
        return XmlWriteFeature.class;
    }

    @Override
    public int getFormatReadFeatures() { return _formatReadFeatures; }

    @Override
    public int getFormatWriteFeatures() { return _formatWriteFeatures; }
    
    /*
    /**********************************************************************
    /* Configuration, XML-specific
    /**********************************************************************
     */

    public String getXMLTextElementName() {
        return _cfgNameForTextElement;
    }

    public XMLInputFactory getXMLInputFactory() {
        return _xmlInputFactory;
    }

    public XMLOutputFactory getXMLOutputFactory() {
        return _xmlOutputFactory;
    }

    /*
    /**********************************************************************
    /* Overrides of public methods: parsing
    /**********************************************************************
     */

    /**
     * Overridden just to prevent trying to optimize access via char array;
     * while nice idea, problem is that we don't have proper hooks to ensure
     * that temporary buffer gets recycled; so let's just use StringReader.
     */
    @Override
    public JsonParser createParser(ObjectReadContext readCtxt, String content) {
        IOContext ioCtxt = _createContext(_createContentReference(content), true);
        return _createParser(readCtxt, ioCtxt, _decorate(ioCtxt, new StringReader(content)));
    }

    @Override
    protected JsonParser _createParser(ObjectReadContext readCtxt, IOContext ctxt, DataInput input)
    {
        return _unsupported();
    }

    /*
    /**********************************************************************
    /* Overrides of public methods: generation
    /**********************************************************************
     */

    @Override
    protected JsonGenerator _createGenerator(ObjectWriteContext writeCtxt,
            IOContext ioCtxt, Writer out)
    {
        // Only care about features and pretty-printer, for now;
        // may add CharacterEscapes in future?

        return _toXmlGenerator(writeCtxt, ioCtxt, _createXmlWriter(out));
    }
    
    @Override
    protected JsonGenerator _createUTF8Generator(ObjectWriteContext writeCtxt,
            IOContext ioCtxt, OutputStream out)
    {
        return _toXmlGenerator(writeCtxt, ioCtxt, _createXmlWriter(out));
    }

    private final XmlPrettyPrinter _xmlPrettyPrinter(ObjectWriteContext writeCtxt)
    {
        PrettyPrinter pp = writeCtxt.getPrettyPrinter();
        if (pp == null) {
            return null;
        }
        // Ideally should catch earlier, but just in case....
        if (!(pp instanceof XmlPrettyPrinter xmlPp)) {
            throw new IllegalStateException("Configured PrettyPrinter not of type `XmlPrettyPrinter` but `"
                    +pp.getClass().getName()+"`");
        }
        return xmlPp;
    }

    /**
     * Overridable method to allow using custom FromXmlParser sub-classes.
     */
    protected ToXmlGenerator _toXmlGenerator(ObjectWriteContext writeCtxt, IOContext ioCtxt,
            XMLStreamWriter sw) {
        return new ToXmlGenerator(writeCtxt, ioCtxt,
                writeCtxt.getStreamWriteFeatures(_streamWriteFeatures),
                writeCtxt.getFormatWriteFeatures(_formatWriteFeatures),
                sw,
                _xmlPrettyPrinter(writeCtxt),
                _nameProcessor,
                _cfgNameForTextElement);
    }

    /*
    /**********************************************************************
    /* Extended public API, mostly for XmlMapper
    /**********************************************************************
     */

    /**
     * Factory method that wraps given {@link XMLStreamReader}, usually to allow
     * partial data-binding.
     *<p>
     * NOTE: {@link StreamReadConstraints#getMaxDocumentLength()} is not enforced for
     * parsers created by this method: given reader reads its source directly, so this
     * factory can not count what is read. To limit length of input, configure
     * the {@link XMLInputFactory} (or the source) that the reader is created with.
     */
    public FromXmlParser createParser(ObjectReadContext readCtxt,
            XMLStreamReader sr) throws IOException
    {
        // note: should NOT move parser if already pointing to START_ELEMENT
        if (sr.getEventType() != XMLStreamConstants.START_ELEMENT) {
            sr = _initializeXmlReader(sr);
        }

        // false -> not managed
        return _fromXmlParser(readCtxt,
                _createContext(_createContentReference(sr), false),
                sr);
    }

    /**
     * Factory method that wraps given {@link XMLStreamWriter}, usually to allow
     * incremental serialization to compose large output by serializing a sequence
     * of individual objects.
     */
    public ToXmlGenerator createGenerator(ObjectWriteContext writeCtxt,
            XMLStreamWriter sw) throws IOException
    {
        sw = _initializeXmlWriter(sw);
        IOContext ioCtxt = _createContext(_createContentReference(sw), false);
        return _toXmlGenerator(writeCtxt, ioCtxt, sw);
    }

    /*
    /**********************************************************************
    /* Internal factory method overrides
    /**********************************************************************
     */

    @Override
    protected FromXmlParser _createParser(ObjectReadContext readCtxt, IOContext ioCtxt,
            InputStream in)
    {
        // [dataformat-xml#609]: `XMLStreamReader` reads from the source itself, so
        //   document length is tracked by counting what it reads
        if (_streamReadConstraints.hasMaxDocumentLength()) {
            in = new LengthCheckingInputStream(in, _streamReadConstraints);
        }
        XMLStreamReader sr;
        try {
            sr = _xmlInputFactory.createXMLStreamReader(in);
        } catch (XMLStreamException e) {
            return StaxUtil.throwAsReadException(e, null);
        } catch (IndexOutOfBoundsException e) {
            return _reportBadXmlReaderCreation(e);
        }
        return _fromXmlParser(readCtxt, ioCtxt, _initializeXmlReader(sr));
    }

    @Override
    protected FromXmlParser _createParser(ObjectReadContext readCtxt, IOContext ioCtxt,
            Reader r)
    {
        // [dataformat-xml#609]: as above, but length counted in `char`s
        if (_streamReadConstraints.hasMaxDocumentLength()) {
            r = new LengthCheckingReader(r, _streamReadConstraints);
        }
        XMLStreamReader sr;
        try {
            sr = _xmlInputFactory.createXMLStreamReader(r);
        } catch (XMLStreamException e) {
            return StaxUtil.throwAsReadException(e, null);
        } catch (IndexOutOfBoundsException e) {
            return _reportBadXmlReaderCreation(e);
        }
        return _fromXmlParser(readCtxt, ioCtxt, _initializeXmlReader(sr));
    }

    @Override
    protected FromXmlParser _createParser(ObjectReadContext readCtxt, IOContext ioCtxt,
            char[] data, int offset, int len,
            boolean recycleBuffer)
    {
        // [dataformat-xml#609]: length known up front for fixed buffers
        _streamReadConstraints.validateDocumentLength(len);
        // !!! TODO: add proper handling of 'recycleBuffer'; currently its handling
        //    is always same as if 'false' was passed
        XMLStreamReader sr;
        try {
            // 03-Jul-2021, tatu: [dataformat-xml#482] non-Stax2 impls unlikely to
            //    support so avoid:
            if (_xmlInputFactory instanceof XMLInputFactory2) {
                sr = _xmlInputFactory.createXMLStreamReader(new Stax2CharArraySource(data, offset, len));
            } else {
                sr = _xmlInputFactory.createXMLStreamReader(new CharArrayReader(data, offset, len));
            }
        } catch (XMLStreamException e) {
            return StaxUtil.throwAsReadException(e, null);
        } catch (IndexOutOfBoundsException e) {
            return _reportBadXmlReaderCreation(e);
        }
        return _fromXmlParser(readCtxt, ioCtxt, _initializeXmlReader(sr));
    }

    @Override
    protected FromXmlParser _createParser(ObjectReadContext readCtxt, IOContext ioCtxt,
            byte[] data, int offset, int len)
    {
        // [dataformat-xml#609]: length known up front for fixed buffers
        _streamReadConstraints.validateDocumentLength(len);
        XMLStreamReader sr;
        try {
            // 03-Jul-2021, tatu: [dataformat-xml#482] non-Stax2 impls unlikely to
            //    support so avoid:
            if (_xmlInputFactory instanceof XMLInputFactory2) {
                sr = _xmlInputFactory.createXMLStreamReader(new Stax2ByteArraySource(data, offset, len));
            } else {
                sr = _xmlInputFactory.createXMLStreamReader(new ByteArrayInputStream(data, offset, len));
            }
        } catch (XMLStreamException e) {
            return StaxUtil.throwAsReadException(e, null);
        } catch (IndexOutOfBoundsException e) {
            return _reportBadXmlReaderCreation(e);
        }
        return _fromXmlParser(readCtxt, ioCtxt, _initializeXmlReader(sr));
    }

    // 24-Jul-2026, tatu: [dataformat-xml#883] JDK's built-in Stax implementation (SJSXP)
    //    has been seen to fail with unchecked exceptions -- instead of the expected
    //    `XMLStreamException` -- while creating the stream reader. 2.x guards against
    //    this in `_createParser(byte[])` (added 04-Dec-2023 while working on
    //    [dataformat-xml#618]) but the check was lost in the 3.x port. Only the `byte[]`
    //    case has actually been seen in the wild; other overloads guarded for symmetry.
    //    Translate to standard read-exception type so callers only ever need to catch
    //    `JacksonException`; same as `Stax2JacksonReaderAdapter.next()` does for the
    //    `next()`-time SJSXP failures that #618 itself was about.
    private <T> T _reportBadXmlReaderCreation(Throwable e) {
        throw new StreamReadException(null,
                "Internal processing error by `XMLInputFactory` of type "
                +ClassUtil.classNameOf(_xmlInputFactory)
                +" when trying to create a parser (consider using Woodstox instead): "
                +e.getMessage(), e);
    }

    /**
     * Overridable method to allow using custom FromXmlParser sub-classes.
     */
    protected FromXmlParser _fromXmlParser(ObjectReadContext readCtxt, IOContext ioCtxt,
            XMLStreamReader sr) {
        return new FromXmlParser(readCtxt, ioCtxt,
                readCtxt.getStreamReadFeatures(_streamReadFeatures),
                readCtxt.getFormatReadFeatures(_formatReadFeatures),
                sr, _nameProcessor, _cfgNameForTextElement);
    }

    /*
    /**********************************************************************
    /* Internal factory methods, XML-specific
    /**********************************************************************
     */

    protected XMLStreamWriter _createXmlWriter(OutputStream out)
    {
        XMLStreamWriter sw;
        try {
            sw = _xmlOutputFactory.createXMLStreamWriter(out, "UTF-8");
        } catch (XMLStreamException e) {
            return StaxUtil.throwAsWriteException(e, null);
        }
        return _initializeXmlWriter(sw);
    }

    protected XMLStreamWriter _createXmlWriter(Writer w)
    {
        XMLStreamWriter sw;
        try {
            sw = _xmlOutputFactory.createXMLStreamWriter(w);
        } catch (XMLStreamException e) {
            return StaxUtil.throwAsWriteException(e, null);
        }
        return _initializeXmlWriter(sw);
    }

    protected final XMLStreamWriter _initializeXmlWriter(XMLStreamWriter sw)
    {
        // And just for Sun Stax parser (JDK default), seems that we better define default namespace
        // (Woodstox doesn't care) -- otherwise it'll add unnecessary odd declaration
        try {
            sw.setDefaultNamespace("");
        } catch (Exception e) {
            throw new StreamWriteException(null, e.getMessage(), e);
        }
        return sw;
    }

    protected final XMLStreamReader _initializeXmlReader(XMLStreamReader sr)
    {
        try {
            // for now, nothing to do... except let's find the root element
            while (sr.next() != XMLStreamConstants.START_ELEMENT) {
                ;
            }
        // [dataformat-xml#609]: constraint violations to be exposed as-is
        } catch (StreamConstraintsException e) {
            throw e;
        // [dataformat-xml#350]: Xerces-backed impl throws non-XMLStreamException so:
        } catch (Exception e) {
            throw new StreamReadException(null, e.getMessage(), e);
        }
        return sr;
    }

    /*
    /**********************************************************************
    /* Helper classes
    /**********************************************************************
     */

    /**
     * {@link InputStream} wrapper that applies
     * {@link StreamReadConstraints#validateDocumentLength} to the number of bytes read
     * so far: {@code XMLStreamReader} reads from the source directly, so Jackson never
     * sees the content itself.
     *<p>
     * What is counted is bytes read from the source, which may run ahead of the actual
     * decoding position, by up to size of the buffer of {@code XMLStreamReader}.
     *
     * @since 3.4
     */
    private final static class LengthCheckingInputStream extends FilterInputStream
    {
        private final StreamReadConstraints _constraints;

        private long _bytesRead;

        LengthCheckingInputStream(InputStream in, StreamReadConstraints constraints) {
            super(in);
            _constraints = constraints;
        }

        @Override
        public int read() throws IOException {
            int b = in.read();
            if (b >= 0) {
                _constraints.validateDocumentLength(++_bytesRead);
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int count = in.read(b, off, len);
            if (count > 0) {
                _bytesRead += count;
                _constraints.validateDocumentLength(_bytesRead);
            }
            return count;
        }

        @Override
        public long skip(long n) throws IOException {
            long count = in.skip(n);
            if (count > 0L) {
                _bytesRead += count;
                _constraints.validateDocumentLength(_bytesRead);
            }
            return count;
        }
    }

    /**
     * {@link Reader} equivalent of {@link LengthCheckingInputStream}: counts
     * {@code char}s, the way {@code ReaderBasedJsonParser} does.
     *
     * @since 3.4
     */
    private final static class LengthCheckingReader extends FilterReader
    {
        private final StreamReadConstraints _constraints;

        private long _charsRead;

        LengthCheckingReader(Reader r, StreamReadConstraints constraints) {
            super(r);
            _constraints = constraints;
        }

        @Override
        public int read() throws IOException {
            int c = in.read();
            if (c >= 0) {
                _constraints.validateDocumentLength(++_charsRead);
            }
            return c;
        }

        @Override
        public int read(char[] cbuf, int off, int len) throws IOException {
            int count = in.read(cbuf, off, len);
            if (count > 0) {
                _charsRead += count;
                _constraints.validateDocumentLength(_charsRead);
            }
            return count;
        }

        @Override
        public long skip(long n) throws IOException {
            long count = in.skip(n);
            if (count > 0L) {
                _charsRead += count;
                _constraints.validateDocumentLength(_charsRead);
            }
            return count;
        }
    }
}
