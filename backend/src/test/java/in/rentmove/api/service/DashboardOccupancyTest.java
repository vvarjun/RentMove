package in.rentmove.api.service;

import in.rentmove.api.model.Property;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DashboardOccupancyTest {
 @Test void saleListingsAreNotVacantHomes() {
  assertEquals("FOR_SALE", DashboardService.occupancyStatus(Property.Category.SALE, false, false));
  assertEquals("VACANT", DashboardService.occupancyStatus(Property.Category.RENT, false, false));
  assertEquals("OCCUPIED", DashboardService.occupancyStatus(Property.Category.RENT, true, false));
  assertEquals("SCHEDULED", DashboardService.occupancyStatus(Property.Category.RENT, false, true));
  // A tenancy still running on a listing that has since been put up for sale is shown as it is.
  assertEquals("OCCUPIED", DashboardService.occupancyStatus(Property.Category.SALE, true, false));
 }
}
