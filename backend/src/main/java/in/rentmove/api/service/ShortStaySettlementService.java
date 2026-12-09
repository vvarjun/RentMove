package in.rentmove.api.service;

import in.rentmove.api.model.AppUser;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only short-stay settlement view for owners. Payouts are not automated in this build. */
@Service
public class ShortStaySettlementService {
 private final JdbcTemplate jdbc;
 public ShortStaySettlementService(JdbcTemplate jdbc){this.jdbc=jdbc;}

 public record Stay(Long bookingId,Long propertyId,String propertyTitle,String guestName,LocalDate checkIn,
                    LocalDate checkOut,int nights,BigDecimal total,BigDecimal commissionPercent,
                    BigDecimal commission,BigDecimal ownerPayout,String commissionStatus,String payoutStatus,
                    String receipt){}
 public record Summary(BigDecimal gross,BigDecimal commission,BigDecimal payoutPending,int confirmedStays){}

 @Transactional(readOnly=true)
 public List<Stay> stays(AppUser owner){
  return jdbc.query("""
   select b.id,b.property_id,p.title,u.name as guest_name,b.check_in,b.check_out,
          (b.check_out-b.check_in) as nights,b.total,b.commission_percent,b.commission_amount,
          b.owner_payout,b.commission_status,b.payout_status,o.receipt
   from short_stay_bookings b
   join properties p on p.id=b.property_id
   join app_users u on u.id=b.guest_id
   left join short_stay_test_orders o on o.booking_id=b.id
   where b.owner_id=? and b.status='CONFIRMED'
   order by b.check_in desc,b.id desc
   """,(rs,n)->new Stay(rs.getLong("id"),rs.getLong("property_id"),rs.getString("title"),
    rs.getString("guest_name"),rs.getDate("check_in").toLocalDate(),rs.getDate("check_out").toLocalDate(),
    rs.getInt("nights"),rs.getBigDecimal("total"),rs.getBigDecimal("commission_percent"),
    rs.getBigDecimal("commission_amount"),rs.getBigDecimal("owner_payout"),
    rs.getString("commission_status"),rs.getString("payout_status"),rs.getString("receipt")),owner.id);
 }

 @Transactional(readOnly=true)
 public Summary summary(AppUser owner){
  return jdbc.queryForObject("""
   select coalesce(sum(total),0) gross,coalesce(sum(commission_amount),0) commission,
          coalesce(sum(case when payout_status='PENDING' then owner_payout else 0 end),0) pending,
          count(*) stays
   from short_stay_bookings where owner_id=? and status='CONFIRMED'
   """,(rs,n)->new Summary(rs.getBigDecimal("gross"),rs.getBigDecimal("commission"),
    rs.getBigDecimal("pending"),rs.getInt("stays")),owner.id);
 }
}
