package it.javaWS.models.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import it.javaWS.models.entities.Bill;
import lombok.Data;

@JsonPropertyOrder({
	"billId",
	"creationDate",
	"description",
	"notes",
	"groupId",
	"amount",
	"buyer",
	"purchasedItems",
	"participants",
	"formerParticipants",
		"transactions"
})
@Data
public class BillDTO {
	
	private Long billId;

	private String description;
	private LocalDate creationDate;
	private BigDecimal amount;
	private String notes;
	private UserDTO buyer;
	private Long groupId;
	private String purchasedItems;
	private Set<UserDTO> participants = Set.of();
	private Set<UserDTO> formerParticipants = Set.of();
	private Set<TransactionDTO> transactions;

	public BillDTO(Bill bill) {
		this.billId = bill.getId();
		this.description = bill.getDescription();
		this.amount = bill.getAmount();
		this.notes = bill.getNotes();
		this.creationDate = bill.getDate();
		this.purchasedItems = bill.getPurchasedItems();

		this.buyer = new UserDTO(bill.getBuyer());
		// Spese personali (tra amici) non hanno gruppo.
		this.groupId = bill.getGroup() != null ? bill.getGroup().getId() : null;

		

	}


}
