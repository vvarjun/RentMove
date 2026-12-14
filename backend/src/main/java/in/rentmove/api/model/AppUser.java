package in.rentmove.api.model;
import jakarta.persistence.*;
@Entity @Table(name="app_users") public class AppUser {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @Column(nullable=false) public String name;
 @Column(nullable=false,unique=true) public String email;
 @Column(name="password_hash",nullable=false) public String passwordHash;
 @Enumerated(EnumType.STRING) @Column(nullable=false) public Role role;
 /** Indian mobile in E.164 (+91XXXXXXXXXX); only used for reminders the user opted in to. */
 public String phone;
 @Column(name="sms_reminders") public boolean smsReminders;
 @Column(name="whatsapp_reminders") public boolean whatsappReminders;
 @Column(name="messaging_consent_at") public java.time.Instant messagingConsentAt;
 @Column(name="verified_at") public java.time.Instant verifiedAt;
 public enum Role { USER,OWNER,ADMIN }
}
