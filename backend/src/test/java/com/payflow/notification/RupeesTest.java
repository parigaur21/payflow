package com.payflow.notification;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RupeesTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            1          | ₹0.01
            99999      | ₹999.99
            125050     | ₹1,250.50
            12345678   | ₹1,23,456.78
            1234567890 | ₹1,23,45,678.90""")
    void groupsDigitsTheIndianWay(long paise, String expected) {
        assertThat(Notifications.rupees(paise)).isEqualTo(expected);
    }
}
