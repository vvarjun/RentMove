package in.rentmove.api.service;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class InspectionServiceTest {
 @Test void onlyRentMoveUploadUrlsAreAcceptedAsPhotos() {
  assertTrue(InspectionService.validPhoto("/api/uploads/files/0123456789abcdef0123456789abcdef.jpg"));
  for (String bad : new String[]{"https://evil.example/x.jpg", "/api/uploads/files/../../etc/passwd",
    "/api/uploads/files/0123456789abcdef0123456789abcdef.svg", "javascript:alert(1)", "", null,
    "/api/uploads/files/0123456789abcdef0123456789abcdef.jpg\n/api/x"})
   assertFalse(InspectionService.validPhoto(bad), String.valueOf(bad));
 }

 @Test void checklistFitsTheColumnLimitsAndHasNoDuplicates() {
  Set<String> seen = new HashSet<>();
  for (String[] row : InspectionService.CHECKLIST) {
   assertTrue(row[0].length() <= 60 && row[1].length() <= 80, row[1]);
   assertTrue(seen.add(row[0] + "|" + row[1]), "duplicate " + row[0] + " " + row[1]);
  }
  assertTrue(InspectionService.CHECKLIST.size() <= InspectionService.MAX_ITEMS);
 }
}
