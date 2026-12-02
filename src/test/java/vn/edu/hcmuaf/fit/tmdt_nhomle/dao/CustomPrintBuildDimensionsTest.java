package vn.edu.hcmuaf.fit.tmdt_nhomle.dao;

import org.junit.jupiter.api.Test;
import java.lang.reflect.Method;
import static org.junit.jupiter.api.Assertions.*;

class CustomPrintBuildDimensionsTest {
    @Test
    void acceptsCompactAndSpacedDimensionsInBothDaos() throws Exception {
        for (Class<?> dao : new Class<?>[]{CustomPrintPricingDao.class, CustomPrintWorkflowDao.class}) {
            Method parse = dao.getDeclaredMethod("parseDimensions", String.class);
            parse.setAccessible(true);
            for (String input : new String[]{"220x220x250 mm", "220 X 220 X 250 mm", "220×220×250 mm", "22x22x25 cm"}) {
                assertArrayEquals(new double[]{220,220,250}, (double[]) parse.invoke(null,input), 0.0001, input);
            }
            assertNull(parse.invoke(null,"220x250 mm"));
            assertNull(parse.invoke(null,"220x0x250 mm"));
        }
    }
}
