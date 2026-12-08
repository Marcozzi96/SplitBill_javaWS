package it.javaWS.services;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.javaWS.models.dto.BillDTO;
import it.javaWS.models.dto.TransactionDTO;
import it.javaWS.models.dto.UserDTO;
import it.javaWS.models.entities.Bill;
import it.javaWS.models.entities.Group;
import it.javaWS.models.entities.ShoppingItem;
import it.javaWS.models.entities.Transaction;
import it.javaWS.models.entities.User;
import it.javaWS.models.entities.UserGroup;
import it.javaWS.repositories.BillRepository;
import it.javaWS.repositories.ShoppingItemRepository;
import it.javaWS.repositories.TransactionRepository;
import it.javaWS.repositories.UserRepository;
import it.javaWS.utils.BillNotFoundException;
import it.javaWS.utils.InvalidBillException;
import it.javaWS.utils.UnauthorizedAccessException;

@Service
public class BillService {

    private final BillRepository billRepository;
    private final TransactionRepository transactionRepository;
    private final BalanceService balanceService;
    private final GroupService groupService;
    private final UserRepository userRepository;
    private final FriendshipService friendshipService;
    private final ShoppingItemRepository shoppingItemRepository;

    public BillService(BillRepository billRepository, TransactionRepository transactionRepository,
            BalanceService balanceService, GroupService groupService, UserRepository userRepository,
            FriendshipService friendshipService, ShoppingItemRepository shoppingItemRepository) {
        this.billRepository = billRepository;
        this.transactionRepository = transactionRepository;
        this.balanceService = balanceService;
        this.groupService = groupService;
        this.userRepository = userRepository;
        this.friendshipService = friendshipService;
        this.shoppingItemRepository = shoppingItemRepository;
    }

    @Transactional
    public Bill createBill(String description, BigDecimal amount, String notes,
            User buyer, Group group, Map<User, BigDecimal> usersDebit, List<ShoppingItem> shoppingItems) {

        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidBillException("L'importo della spesa deve essere positivo");
        }

        if (usersDebit == null || usersDebit.isEmpty()) {
            throw new InvalidBillException("La mappa dei debiti non può essere vuota");
        }

        BigDecimal totalDebit = usersDebit.values().stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (amount.compareTo(totalDebit) != 0) {
            throw new InvalidBillException("La somma dei debiti (" + totalDebit
                    + ") non corrisponde all'importo totale (" + amount + ")");
        }

        if (group == null) {
            Set<User> participants = new HashSet<>(usersDebit.keySet());
            participants.add(buyer);
            if (participants.size() < 2) {
                throw new InvalidBillException("Una spesa personale deve coinvolgere almeno 2 partecipanti");
            }
        }

        Bill bill = new Bill();
        bill.setDescription(description);
        bill.setAmount(amount);
        bill.setNotes(notes);
        bill.setDate(LocalDate.now());
        bill.setBuyer(buyer);
        bill.setGroup(group);

        Bill savedBill = billRepository.save(bill);
        savedBill.setTransactions(new LinkedList<>());

        // Il credito del buyer è uguale alla somma dei debiti degli altri partecipanti.
        // Se il buyer è anche debitore, il proprio debito riduce il credito in modo implicito.
        BigDecimal buyerCredit = BigDecimal.ZERO;
        for (User user : usersDebit.keySet()) {
            if (!user.getId().equals(buyer.getId())) {
                Transaction t = new Transaction();
                t.setUser(user);
                t.setBill(savedBill);
                t.setGroup(group);
                BigDecimal debit = usersDebit.get(user);
                t.setAmount(debit.negate());
                buyerCredit = buyerCredit.add(debit);
                savedBill.getTransactions().add(transactionRepository.save(t));
            }
        }

        Transaction buyerTransaction = new Transaction();
        buyerTransaction.setUser(buyer);
        buyerTransaction.setBill(savedBill);
        buyerTransaction.setGroup(group);
        buyerTransaction.setAmount(buyerCredit);
        savedBill.getTransactions().add(transactionRepository.save(buyerTransaction));

        balanceService.applyBill(savedBill);

        // Articoli della lista spesa acquistati con questa spesa: li marca come
        // comprati e salva sulla spesa uno snapshot testuale ("nome" oppure
        // "nome (nota)"). Update/delete della spesa non retroagiscono sulla lista.
        if (shoppingItems != null && !shoppingItems.isEmpty()) {
            List<String> voci = new LinkedList<>();
            for (ShoppingItem item : shoppingItems.stream()
                    .sorted(Comparator.comparing(ShoppingItem::getId)).toList()) {
                item.setToBuy(false);
                shoppingItemRepository.save(item);
                voci.add(item.getNote() != null && !item.getNote().isBlank()
                        ? item.getName() + " (" + item.getNote() + ")"
                        : item.getName());
            }
            savedBill.setPurchasedItems(String.join(", ", voci));
        }

        return savedBill;
    }

    @Transactional
    public BillDTO createBillDto(String description, BigDecimal amount, String notes,
            User buyer, Group group, Map<User, BigDecimal> usersDebit, List<ShoppingItem> shoppingItems) {
        return toBillDto(createBill(description, amount, notes, buyer, group, usersDebit, shoppingItems));
    }

    @Transactional(readOnly = true)
    public List<Bill> getBillsByGroup(Long groupId) {
        return billRepository.findByGroupId(groupId);
    }

    @Transactional(readOnly = true)
    public Page<BillDTO> getBillsByGroup(Long groupId, Pageable pageable) {
        Page<Bill> bills = billRepository.findByGroupIdOrderByDateDescIdDesc(groupId, pageable);
        return bills.map(this::toBillDto);
    }

    @Transactional(readOnly = true)
    public List<Bill> getBillsWhereUserIsBuyer(Long userId) {
        return billRepository.findByBuyer_Id(userId);
    }

    @Transactional(readOnly = true)
    public Page<BillDTO> getBillsWhereUserIsBuyer(Long userId, Pageable pageable) {
        Page<Bill> bills = billRepository.findByBuyer_IdOrderByDateDescIdDesc(userId, pageable);
        return bills.map(this::toBillDto);
    }

    @Transactional(readOnly = true)
    public List<Transaction> getTransactionsByBillId(Long billId) {
        return transactionRepository.findByBill_Id(billId);
    }

    @Transactional(readOnly = true)
    public Set<TransactionDTO> getTransactionDtosByBillId(Long billId) {
        return transactionRepository.findByBill_Id(billId).stream()
                .map(TransactionDTO::new)
                .collect(Collectors.toSet());
    }

    @Transactional(readOnly = true)
    public List<Bill> getBillsByUserId(Long userId) {
        return billRepository.findBillsByUserIdThroughTransactions(userId);
    }

    @Transactional(readOnly = true)
    public Page<BillDTO> getBillsByUserId(Long userId, Pageable pageable) {
        Page<Bill> bills = billRepository.findBillsByUserIdThroughTransactions(userId, pageable);
        List<BillDTO> dtos = bills.getContent().stream()
                .map(this::toBillDto)
                .toList();
        return new PageImpl<>(dtos, pageable, bills.getTotalElements());
    }

    @Transactional(readOnly = true)
    public Page<BillDTO> getPersonalBillsBetweenUsers(Long userId, Long friendId, Pageable pageable) {
        Page<Bill> bills = billRepository.findPersonalBillsBetweenUsers(userId, friendId, pageable);
        List<BillDTO> dtos = bills.getContent().stream()
                .map(this::toBillDto)
                .toList();
        return new PageImpl<>(dtos, pageable, bills.getTotalElements());
    }

    @Transactional(readOnly = true)
    public Bill getBill(Long id) {
        return billRepository.findById(id)
                .orElseThrow(() -> new BillNotFoundException("Spesa non trovata"));
    }

    @Transactional(readOnly = true)
    public BillDTO getBillDto(Long id) {
        return toBillDto(getBill(id));
    }

    @Transactional
    public void deleteBill(Long id) {
        Bill bill = getBill(id);
        assertFormerMemberBalancesUnaffectedByDeletion(bill);
        balanceService.revertBill(bill);
        transactionRepository.deleteAll(transactionRepository.findByBill_Id(bill.getId()));
        billRepository.delete(bill);
    }

    @Transactional
    public void updateBill(Bill bill) {
        billRepository.save(bill);
    }

    @Transactional
    public BillDTO updateBill(Long billId, Long requestingUserId, String description,
            BigDecimal amount, String notes, Long buyerId, Map<Long, BigDecimal> usersDebit) {

        Bill bill = getBill(billId);

        Group group = bill.getGroup();
        if (group != null) {
            // Qualsiasi membro attivo del gruppo può modificare le spese del gruppo.
            if (!groupService.existsByGroupIdAndUserId(group.getId(), requestingUserId)) {
                throw new UnauthorizedAccessException("Non sei autorizzato a modificare questa spesa");
            }
        } else {
            // Spesa personale: può modificarla chiunque sia coinvolto (buyer o debitore).
            boolean involved = bill.getBuyer().getId().equals(requestingUserId)
                    || transactionRepository.findByBill_Id(billId).stream()
                            .anyMatch(t -> t.getUser().getId().equals(requestingUserId));
            if (!involved) {
                throw new UnauthorizedAccessException("Non sei autorizzato a modificare questa spesa");
            }
        }

        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidBillException("L'importo della spesa deve essere positivo");
        }

        if (usersDebit == null || usersDebit.isEmpty()) {
            throw new InvalidBillException("La mappa dei debiti non può essere vuota");
        }

        BigDecimal totalDebit = usersDebit.values().stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (amount.compareTo(totalDebit) != 0) {
            throw new InvalidBillException("La somma dei debiti (" + totalDebit
                    + ") non corrisponde all'importo totale (" + amount + ")");
        }

        // Chi ha pagato: default il buyer attuale; buyerId consente di cambiarlo.
        User buyer = bill.getBuyer();
        if (buyerId != null && !buyerId.equals(buyer.getId())) {
            buyer = userRepository.findById(buyerId)
                    .orElseThrow(() -> new InvalidBillException("Buyer non trovato"));
        }
        final Long effectiveBuyerId = buyer.getId();
        assertFormerMemberBalancesUnchanged(bill, effectiveBuyerId, usersDebit);

        if (group == null) {
            Set<Long> participantIds = new HashSet<>(usersDebit.keySet());
            participantIds.add(effectiveBuyerId);
            if (participantIds.size() < 2) {
                throw new InvalidBillException("Una spesa personale deve coinvolgere almeno 2 partecipanti");
            }
        }

        Set<Long> debtorIds = usersDebit.keySet();
        List<User> debtors;
        if (group != null) {
            // Un buyer uscito resta valido soltanto se era già il buyer della spesa.
            if (!effectiveBuyerId.equals(bill.getBuyer().getId())
                    && !groupService.existsByGroupIdAndUserId(group.getId(), effectiveBuyerId)) {
                throw new InvalidBillException("Il buyer deve far parte del gruppo");
            }
            Set<UserGroup> userGroups = groupService.getUserGroup(group.getId(), debtorIds);
            if (userGroups.size() != debtorIds.size()) {
                throw new InvalidBillException("Non tutti i debitori fanno parte del gruppo");
            }
            debtors = userGroups.stream().map(UserGroup::getUser).toList();
        } else {
            // Spesa personale: debitori esistenti e (tranne il buyer) amici del buyer.
            debtors = userRepository.findAllById(debtorIds);
            if (debtors.size() != debtorIds.size()) {
                throw new InvalidBillException("Uno o più debitori non esistono");
            }
            Set<Long> otherIds = debtorIds.stream()
                    .filter(id -> !id.equals(effectiveBuyerId))
                    .collect(Collectors.toSet());
            if (!otherIds.isEmpty() && !friendshipService.areAllFriends(effectiveBuyerId, otherIds)) {
                throw new InvalidBillException("I debitori di una spesa personale devono essere amici del buyer");
            }
        }

        // Gli utenti eliminati (soft delete) già coinvolti nella spesa restano ammessi
        // (altrimenti la spesa non sarebbe più modificabile); si bloccano solo gli
        // eliminati "nuovi": mai presenti prima, oppure scelti come nuovo buyer.
        Set<Long> partecipantiEsistenti = transactionRepository.findByBill_Id(billId).stream()
                .map(t -> t.getUser().getId())
                .collect(Collectors.toSet());
        partecipantiEsistenti.add(bill.getBuyer().getId());
        if (buyer.isDeleted() && !partecipantiEsistenti.contains(effectiveBuyerId)) {
            throw new InvalidBillException("Un utente eliminato non può partecipare a nuove spese");
        }
        for (User debtor : debtors) {
            if (debtor.isDeleted() && !partecipantiEsistenti.contains(debtor.getId())) {
                throw new InvalidBillException("Un utente eliminato non può partecipare a nuove spese");
            }
        }

        balanceService.revertBill(bill);
        transactionRepository.deleteAll(transactionRepository.findByBill_Id(bill.getId()));

        bill.setDescription(description);
        bill.setAmount(amount);
        bill.setNotes(notes);
        bill.setDate(LocalDate.now());
        bill.setBuyer(buyer);
        bill.setTransactions(new LinkedList<>());

        BigDecimal buyerCredit = BigDecimal.ZERO;

        for (User debtor : debtors) {
            BigDecimal debit = usersDebit.get(debtor.getId());
            if (!debtor.getId().equals(buyer.getId())) {
                Transaction t = new Transaction();
                t.setUser(debtor);
                t.setBill(bill);
                t.setGroup(group);
                t.setAmount(debit.negate());
                buyerCredit = buyerCredit.add(debit);
                bill.getTransactions().add(transactionRepository.save(t));
            }
        }

        Transaction buyerTransaction = new Transaction();
        buyerTransaction.setUser(buyer);
        buyerTransaction.setBill(bill);
        buyerTransaction.setGroup(group);
        buyerTransaction.setAmount(buyerCredit);
        bill.getTransactions().add(transactionRepository.save(buyerTransaction));

        Bill updatedBill = billRepository.save(bill);
        balanceService.applyBill(updatedBill);

        return toBillDto(updatedBill);
    }

    private Map<Long, BigDecimal> getBillNetAmounts(Long billId) {
        return transactionRepository.findByBill_Id(billId).stream()
                .collect(Collectors.toMap(t -> t.getUser().getId(), Transaction::getAmount, BigDecimal::add));
    }

    private Map<Long, BigDecimal> getUpdatedNetAmounts(Long buyerId, Map<Long, BigDecimal> usersDebit) {
        Map<Long, BigDecimal> netAmounts = new HashMap<>();
        BigDecimal buyerCredit = BigDecimal.ZERO;
        for (Map.Entry<Long, BigDecimal> entry : usersDebit.entrySet()) {
            if (!entry.getKey().equals(buyerId)) {
                netAmounts.merge(entry.getKey(), entry.getValue().negate(), BigDecimal::add);
                buyerCredit = buyerCredit.add(entry.getValue());
            }
        }
        netAmounts.merge(buyerId, buyerCredit, BigDecimal::add);
        return netAmounts;
    }

    private Set<Long> getFormerMemberIds(Group group, Set<Long> userIds) {
        if (group == null || userIds.isEmpty()) {
            return Set.of();
        }
        return groupService.getUserGroup(group.getId(), userIds).stream()
                .filter(userGroup -> userGroup.getDataUscita() != null)
                .map(userGroup -> userGroup.getUser().getId())
                .collect(Collectors.toSet());
    }

    private void assertFormerMemberBalancesUnchanged(Bill bill, Long buyerId, Map<Long, BigDecimal> usersDebit) {
        if (bill.getGroup() == null) {
            return;
        }
        Map<Long, BigDecimal> originalNetAmounts = getBillNetAmounts(bill.getId());
        Map<Long, BigDecimal> updatedNetAmounts = getUpdatedNetAmounts(buyerId, usersDebit);
        Set<Long> participantIds = new HashSet<>(originalNetAmounts.keySet());
        participantIds.addAll(updatedNetAmounts.keySet());

        for (Long formerMemberId : getFormerMemberIds(bill.getGroup(), participantIds)) {
            BigDecimal originalAmount = originalNetAmounts.getOrDefault(formerMemberId, BigDecimal.ZERO);
            BigDecimal updatedAmount = updatedNetAmounts.getOrDefault(formerMemberId, BigDecimal.ZERO);
            if (originalAmount.compareTo(updatedAmount) != 0) {
                throw new InvalidBillException("La modifica non può cambiare i saldi degli ex membri del gruppo");
            }
        }
    }

    private void assertFormerMemberBalancesUnaffectedByDeletion(Bill bill) {
        if (bill.getGroup() == null) {
            return;
        }
        Map<Long, BigDecimal> originalNetAmounts = getBillNetAmounts(bill.getId());
        for (Long formerMemberId : getFormerMemberIds(bill.getGroup(), originalNetAmounts.keySet())) {
            if (originalNetAmounts.get(formerMemberId).compareTo(BigDecimal.ZERO) != 0) {
                throw new InvalidBillException(
                        "La spesa non può essere eliminata perché cambierebbe i saldi degli ex membri del gruppo");
            }
        }
    }

    private BillDTO toBillDto(Bill bill) {
        BillDTO dto = new BillDTO(bill);
        List<Transaction> billTransactions = transactionRepository.findByBill_Id(bill.getId());
        Set<TransactionDTO> transactions = billTransactions.stream()
                .map(TransactionDTO::new)
                .collect(Collectors.toSet());
        dto.setTransactions(transactions);
        Set<UserDTO> participants = billTransactions.stream()
                .map(transaction -> new UserDTO(transaction.getUser()))
                .collect(Collectors.toSet());
        participants.add(new UserDTO(bill.getBuyer()));
        dto.setParticipants(participants);
        if (bill.getGroup() != null) {
            Set<Long> participantIds = transactions.stream().map(TransactionDTO::getUserId).collect(Collectors.toSet());
            participantIds.add(bill.getBuyer().getId());
            dto.setFormerParticipants(groupService.getUserGroup(bill.getGroup().getId(), participantIds).stream()
                    .filter(userGroup -> userGroup.getDataUscita() != null)
                    .map(userGroup -> new UserDTO(userGroup.getUser()))
                    .collect(Collectors.toSet()));
        }
        return dto;
    }
}
