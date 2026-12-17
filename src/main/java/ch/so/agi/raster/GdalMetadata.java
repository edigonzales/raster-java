package ch.so.agi.raster;

import ch.so.agi.raster.RasterMetadata.BandMetadata;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

final class GdalMetadata {
    private GdalMetadata() {}

    static List<BandMetadata> read(InputStream input, int bandCount) throws IOException {
        var result = Collections.nCopies(bandCount, BandMetadata.EMPTY);
        if (input == null) return result;
        var items = new HashMap<Integer, Map<String, String>>();
        XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setXMLResolver((publicId, systemId, baseUri, namespace) -> {
            throw new XMLStreamException("External resources are unsupported in GDAL metadata");
        });
        try {
            var xml = factory.createXMLStreamReader(input, "UTF-8");
            try {
                int depth = 0;
                while (xml.hasNext()) {
                    int event = xml.next();
                    if (event == XMLStreamConstants.DTD || event == XMLStreamConstants.ENTITY_REFERENCE) {
                        throw new XMLStreamException("DTD and external entities are unsupported");
                    }
                    if (event == XMLStreamConstants.END_ELEMENT) depth--;
                    if (event != XMLStreamConstants.START_ELEMENT) continue;
                    depth++;
                    if (depth == 1 && !xml.getLocalName().equals("GDALMetadata")) {
                        throw new XMLStreamException("Expected a GDALMetadata element");
                    }
                    if (depth != 2 || !xml.getLocalName().equals("Item")) continue;
                    String name = xml.getAttributeValue(null, "name");
                    if (name == null) continue;
                    String sample = xml.getAttributeValue(null, "sample");
                    String domain = xml.getAttributeValue(null, "domain");
                    boolean datasetLevel = sample == null || sample.strip().equals("-1");
                    if (datasetLevel && (domain == null || domain.isEmpty()) && name.equalsIgnoreCase("NODATA_VALUES")) {
                        throw new XMLStreamException("GDAL tuple NoData masks are unsupported");
                    }
                    String role = xml.getAttributeValue(null, "role");
                    if (role == null || datasetLevel) continue;
                    role = role.toLowerCase(Locale.ROOT);
                    if (!role.equals("description") && !role.equals("scale") && !role.equals("offset")
                            && !role.equals("unittype") && !role.equals("colorinterp")) continue;
                    int band = Integer.parseInt(sample.strip());
                    if (band < 0 || band >= bandCount) throw new XMLStreamException("GDAL band index is out of range");
                    String text = xml.getElementText();
                    depth--;
                    var values = items.computeIfAbsent(band, ignored -> new HashMap<>());
                    if (values.putIfAbsent(role, text) != null) {
                        throw new XMLStreamException("Duplicate band " + role);
                    }
                }
            } finally {
                xml.close();
            }
            if (items.isEmpty()) return result;
            var bands = new ArrayList<>(result);
            items.forEach((index, values) -> bands.set(index, new BandMetadata(
                    decode(values.get("description")), number(values.get("scale")), number(values.get("offset")),
                    decode(values.get("unittype")), decode(values.get("colorinterp")))));
            return bands;
        } catch (XMLStreamException | NumberFormatException e) {
            throw new IOException("Invalid GDAL_METADATA: " + e.getMessage(), e);
        }
    }

    static byte[] encode(List<BandMetadata> bands) throws IOException {
        if (bands.stream().allMatch(BandMetadata.EMPTY::equals)) return new byte[0];
        var text = new StringWriter();
        try {
            var xml = XMLOutputFactory.newDefaultFactory().createXMLStreamWriter(text);
            try {
                xml.writeStartElement("GDALMetadata");
                for (int i = 0; i < bands.size(); i++) {
                    var band = bands.get(i);
                    if (band.description().isPresent()) textItem(xml, i, "description", band.description().get());
                    if (band.unit().isPresent()) textItem(xml, i, "unittype", band.unit().get());
                    if (band.colorInterpretation().isPresent()) {
                        textItem(xml, i, "colorinterp", band.colorInterpretation().get());
                    }
                    if (band.scale().isPresent()) item(xml, i, "scale", finiteText(band.scale().getAsDouble()));
                    if (band.offset().isPresent()) item(xml, i, "offset", finiteText(band.offset().getAsDouble()));
                }
                xml.writeEndElement();
            } finally {
                xml.close();
            }
        } catch (XMLStreamException e) {
            throw new IOException("Cannot encode GDAL band metadata", e);
        }
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void textItem(XMLStreamWriter xml, int band, String role, String value)
            throws IOException, XMLStreamException {
        if (!value.codePoints().allMatch(GdalMetadata::xmlCharacter)) {
            throw new IOException("Band " + role + " contains a character outside XML 1.0");
        }
        item(xml, band, role, value.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")
                .replace("\r", "&#13;").replace("\ufeff", "&#xFEFF;"));
    }

    private static boolean xmlCharacter(int c) {
        return c == 9 || c == 10 || c == 13 || c >= 32 && (c <= 0xd7ff
                || c >= 0xe000 && c <= 0xfffd || c >= 0x10000);
    }

    private static String finiteText(double number) throws IOException {
        if (!Double.isFinite(number)) throw new IOException("Non-finite GDAL band scale or offset");
        return Double.toString(number);
    }

    private static void item(XMLStreamWriter xml, int band, String role, String value) throws XMLStreamException {
        xml.writeStartElement("Item");
        xml.writeAttribute("name", role.toUpperCase(Locale.ROOT));
        xml.writeAttribute("sample", Integer.toString(band));
        xml.writeAttribute("role", role);
        xml.writeCharacters(value);
        xml.writeEndElement();
    }

    private static OptionalDouble number(String text) {
        if (text == null) return OptionalDouble.empty();
        double number = Double.parseDouble(text);
        if (!Double.isFinite(number)) throw new NumberFormatException("Non-finite scale or offset");
        return OptionalDouble.of(number);
    }

    private static Optional<String> decode(String text) {
        if (text == null) return Optional.empty();
        // GTiff escapes Item values before serializing the XML tree. Decode the inner escapes once.
        return Optional.of(text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&apos;", "'").replace("&#13;", "\r").replace("&#xFEFF;", "\ufeff").replace("&amp;", "&"));
    }
}
