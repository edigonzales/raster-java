package ch.so.agi.raster;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;

final class GdalMetadata {
    private GdalMetadata() {}

    static List<RasterMetadata.BandMetadata> read(InputStream input, int bandCount) throws IOException {
        var empty = new RasterMetadata.BandMetadata(Optional.empty(), OptionalDouble.empty(), OptionalDouble.empty());
        if (input == null) return Collections.nCopies(bandCount, empty);
        var result = new ArrayList<>(Collections.nCopies(bandCount, empty));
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
                    if (!role.equals("description") && !role.equals("scale") && !role.equals("offset")) continue;
                    int band = Integer.parseInt(sample.strip());
                    if (band < 0 || band >= bandCount) throw new XMLStreamException("GDAL band index is out of range");
                    var old = result.get(band);
                    String text = xml.getElementText();
                    depth--;
                    var value = switch (role) {
                        case "description" -> {
                            if (old.description().isPresent()) throw new XMLStreamException("Duplicate band description");
                            yield new RasterMetadata.BandMetadata(Optional.of(description(text)), old.scale(), old.offset());
                        }
                        case "scale" -> {
                            if (old.scale().isPresent()) throw new XMLStreamException("Duplicate band scale");
                            yield new RasterMetadata.BandMetadata(old.description(), number(text), old.offset());
                        }
                        case "offset" -> {
                            if (old.offset().isPresent()) throw new XMLStreamException("Duplicate band offset");
                            yield new RasterMetadata.BandMetadata(old.description(), old.scale(), number(text));
                        }
                        default -> throw new AssertionError(role);
                    };
                    result.set(band, value);
                }
            } finally {
                xml.close();
            }
        } catch (XMLStreamException | NumberFormatException e) {
            throw new IOException("Invalid GDAL_METADATA: " + e.getMessage(), e);
        }
        return result;
    }

    private static OptionalDouble number(String text) {
        double number = Double.parseDouble(text);
        if (!Double.isFinite(number)) throw new NumberFormatException("Non-finite scale or offset");
        return OptionalDouble.of(number);
    }

    private static String description(String text) {
        // GTiff escapes Item values before serializing the XML tree. Decode the inner escapes once.
        return text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&apos;", "'").replace("&#xFEFF;", "\ufeff").replace("&amp;", "&");
    }
}
