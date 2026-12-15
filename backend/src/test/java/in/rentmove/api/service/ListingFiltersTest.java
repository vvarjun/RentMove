package in.rentmove.api.service;

import in.rentmove.api.model.Property;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ListingFiltersTest {
 @Test void searchesDescribeThemselves() {
  assertEquals("Apartments for rent within 5 km of Kakkanad up to Rs 25,000", ListingFilters.describe(
    new ListingFilters.Criteria(null, Property.Category.RENT, Property.PropertyType.APARTMENT, new BigDecimal("25000"), null, "Kakkanad", 5)));
  assertEquals("Homes (short stays) in Munnar", ListingFilters.describe(
    new ListingFilters.Criteria("Munnar", null, null, null, Property.StayType.SHORT_TERM, null, null)));
  assertEquals("Plots for sale within 10 km of Thrissur", ListingFilters.describe(
    new ListingFilters.Criteria(null, Property.Category.SALE, Property.PropertyType.PLOT, null, null, "Thrissur", null)));
  assertTrue(new ListingFilters.Criteria(" ", null, null, null, null, "", null).empty());
 }

 @Test void filtersAreBoundNotConcatenated() {
  StringBuilder sql = new StringBuilder("select p.id from properties p where true");
  List<Object> args = new ArrayList<>();
  ListingFilters.apply(sql, args, new ListingFilters.Criteria("Ko'chi%", Property.Category.RENT, null, null, null, null, null),
    new ListingFilters.Point(10.0, 76.3, 5, "Kakkanad"));
  assertFalse(sql.toString().contains("Ko'chi"));
  assertEquals(List.of("%ko'chi!%%", "RENT", 76.3, 10.0, 5000.0), args);
  assertTrue(sql.toString().contains("ST_DWithin"));
 }
}
