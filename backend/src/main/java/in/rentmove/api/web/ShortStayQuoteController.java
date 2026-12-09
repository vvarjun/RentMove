package in.rentmove.api.web;

import in.rentmove.api.service.ShortStayQuoteService;
import java.time.LocalDate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/short-stays")
public class ShortStayQuoteController {
 private final ShortStayQuoteService quotes;
 public ShortStayQuoteController(ShortStayQuoteService quotes) { this.quotes = quotes; }

 @GetMapping("/quote")
 public ShortStayQuoteService.Quote quote(@RequestParam Long propertyId, @RequestParam LocalDate checkIn, @RequestParam LocalDate checkOut) {
  return quotes.quote(propertyId, checkIn, checkOut);
 }
}
