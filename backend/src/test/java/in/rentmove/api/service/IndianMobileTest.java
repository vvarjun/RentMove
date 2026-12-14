package in.rentmove.api.service;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IndianMobileTest {
 @Test void acceptsCommonWaysOfWritingANumber() {
  for (String in : new String[]{"9876543210", "98765 43210", "098765-43210", "+91 98765 43210", "+919876543210",
    "91 98765 43210", "(+91) 98765.43210"})
   assertEquals("+919876543210", IndianMobile.normalise(in).orElseThrow(), in);
 }
 @Test void refusesLandlinesForeignAndJunk() {
  for (String in : new String[]{"", "12345", "5876543210", "+1 415 555 0100", "+44 7700 900123", "98765432101",
    "abcdefghij", "+91 0484 2345678", null})
   assertTrue(IndianMobile.normalise(in).isEmpty(), String.valueOf(in));
 }
 @Test void prettyPrints() {
  assertEquals("+91 98765 43210", IndianMobile.pretty("+919876543210"));
  assertNull(IndianMobile.pretty(null));
 }
}
