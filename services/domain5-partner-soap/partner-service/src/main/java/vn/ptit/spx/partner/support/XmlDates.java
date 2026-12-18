package vn.ptit.spx.partner.support;

import javax.xml.datatype.DatatypeConfigurationException;
import javax.xml.datatype.DatatypeFactory;
import javax.xml.datatype.XMLGregorianCalendar;

/** Chuyển chuỗi ISO (yyyy-MM-dd hoặc yyyy-MM-ddTHH:mm:ssZ) sang kiểu xs:date / xs:dateTime của SOAP. */
public final class XmlDates {

    private static final DatatypeFactory FACTORY;

    static {
        try {
            FACTORY = DatatypeFactory.newInstance();
        } catch (DatatypeConfigurationException e) {
            throw new IllegalStateException(e);
        }
    }

    private XmlDates() {}

    /** @return null nếu chuỗi rỗng hoặc không đúng định dạng */
    public static XMLGregorianCalendar parse(String iso) {
        if (iso == null || iso.isBlank() || "null".equals(iso)) return null;
        try {
            return FACTORY.newXMLGregorianCalendar(iso.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
