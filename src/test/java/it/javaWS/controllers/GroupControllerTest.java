package it.javaWS.controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.hasItem;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import it.javaWS.models.dto.GroupMemberDTO;
import it.javaWS.models.entities.Bill;
import it.javaWS.models.entities.Group;
import it.javaWS.models.entities.Transaction;
import it.javaWS.models.entities.User;
import it.javaWS.models.entities.UserGroup;
import it.javaWS.models.enums.GroupRole;
import it.javaWS.enums.StatoAmicizia;
import it.javaWS.models.entities.Friendship;
import it.javaWS.repositories.BillRepository;
import it.javaWS.repositories.FriendshipRepository;
import it.javaWS.repositories.GroupRepository;
import it.javaWS.repositories.TransactionRepository;
import it.javaWS.repositories.UserGroupRepository;
import it.javaWS.repositories.UserRepository;
import it.javaWS.services.BalanceService;
import it.javaWS.services.BillService;
import it.javaWS.services.GroupService;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class GroupControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private GroupRepository groupRepository;

    @Autowired
    private UserGroupRepository userGroupRepository;

    @Autowired
    private BillRepository billRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private FriendshipRepository friendshipRepository;

    @Autowired
    private BalanceService balanceService;

    @Autowired
    private BillService billService;

    @Autowired
    private GroupService groupService;

    @Autowired
    private it.javaWS.repositories.PaymentRepository paymentRepository;

    @Test
    void getGroupMembers_asMember_returnsOk() throws Exception {
        User member = createUser("member", "member@example.com");
        Group group = createGroup("Trip");
        addMember(group, member, GroupRole.MEMBER);

        mockMvc.perform(get("/groups/{groupId}/members", group.getId())
                        .with(user(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].userId").value(member.getId()));
    }

    @Test
    void getGroupMembers_asNonMember_returnsForbidden() throws Exception {
        User member = createUser("member", "member@example.com");
        User outsider = createUser("outsider", "outsider@example.com");
        Group group = createGroup("Trip");
        addMember(group, member, GroupRole.MEMBER);

        mockMvc.perform(get("/groups/{groupId}/members", group.getId())
                        .with(user(outsider)))
                .andExpect(status().isForbidden());
    }

    @Test
    void getGroupMembers_showsRelazioneAmicizia() throws Exception {
        User sender = createUser("sender", "sender@example.com");
        User recipient = createUser("recipient", "recipient@example.com");
        Group group = createGroup("Trip");
        addMember(group, sender, GroupRole.ADMIN);
        addMember(group, recipient, GroupRole.MEMBER);

        // Senza alcuna amicizia la relazione è NESSUNA
        mockMvc.perform(get("/groups/{groupId}/members", group.getId())
                        .with(user(sender)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.userId == %d)].relazione".formatted(recipient.getId()),
                        hasItem("NESSUNA")));

        mockMvc.perform(post("/user/sendFriendshipRequest")
                        .with(user(sender))
                        .param("name", recipient.getUsername())
                        .param("message", "Ciao"))
                .andExpect(status().isOk());

        // Per il mittente la richiesta risulta inviata
        mockMvc.perform(get("/groups/{groupId}/members", group.getId())
                        .with(user(sender)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.userId == %d)].relazione".formatted(recipient.getId()),
                        hasItem("RICHIESTA_INVIATA")));

        // Per il destinatario la richiesta risulta ricevuta
        mockMvc.perform(get("/groups/{groupId}/members", group.getId())
                        .with(user(recipient)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.userId == %d)].relazione".formatted(sender.getId()),
                        hasItem("RICHIESTA_RICEVUTA")));
    }

    @Test
    void updateGroup_asAdmin_returnsOk() throws Exception {
        User admin = createUser("admin", "admin@example.com");
        Group group = createGroup("Trip");
        addMember(group, admin, GroupRole.ADMIN);

        mockMvc.perform(put("/groups/{groupId}", group.getId())
                        .with(user(admin))
                        .param("name", "New Trip Name")
                        .param("description", "Updated description"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("New Trip Name"));
    }

    @Test
    void updateGroup_asMember_returnsForbidden() throws Exception {
        User member = createUser("member", "member@example.com");
        Group group = createGroup("Trip");
        addMember(group, member, GroupRole.MEMBER);

        mockMvc.perform(put("/groups/{groupId}", group.getId())
                        .with(user(member))
                        .param("name", "New Trip Name"))
                .andExpect(status().isForbidden());
    }

    @Test
    void getSettlementStatus_returnsPendingDebts() throws Exception {
        User buyer = createUser("buyer", "buyer@example.com");
        User debtor = createUser("debtor", "debtor@example.com");
        Group group = createGroup("Trip");
        addMember(group, buyer, GroupRole.MEMBER);
        addMember(group, debtor, GroupRole.MEMBER);
        createBillWithBalance(group, buyer, debtor, new BigDecimal("100"));

        mockMvc.perform(get("/groups/{groupId}/settlement-status", group.getId())
                        .with(user(buyer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].debtor.userId").value(debtor.getId()))
                .andExpect(jsonPath("$[0].creditor.userId").value(buyer.getId()))
                .andExpect(jsonPath("$[0].amount").value(100));
    }

    @Test
    void deleteGroup_asAdminWithoutForce_withPendingDebts_returnsConflict() throws Exception {
        User admin = createUser("admin", "admin@example.com");
        User debtor = createUser("debtor", "debtor@example.com");
        Group group = createGroup("Trip");
        addMember(group, admin, GroupRole.ADMIN);
        addMember(group, debtor, GroupRole.MEMBER);
        createBillWithBalance(group, admin, debtor, new BigDecimal("100"));

        mockMvc.perform(delete("/groups/{groupId}", group.getId())
                        .with(user(admin)))
                .andExpect(status().isConflict());
    }

    @Test
    void deleteGroup_asAdminWithForce_returnsOk() throws Exception {
        User admin = createUser("admin", "admin@example.com");
        User debtor = createUser("debtor", "debtor@example.com");
        Group group = createGroup("Trip");
        addMember(group, admin, GroupRole.ADMIN);
        addMember(group, debtor, GroupRole.MEMBER);
        createBill(group, admin, debtor, new BigDecimal("100"));

        mockMvc.perform(delete("/groups/{groupId}", group.getId())
                        .with(user(admin))
                        .param("force", "true"))
                .andExpect(status().isOk());
    }

    @Test
    void deleteGroup_asMember_returnsForbidden() throws Exception {
        User member = createUser("member", "member@example.com");
        Group group = createGroup("Trip");
        addMember(group, member, GroupRole.MEMBER);

        mockMvc.perform(delete("/groups/{groupId}", group.getId())
                        .with(user(member)))
                .andExpect(status().isForbidden());
    }

    @Test
    void getMyGroupBalance_asMember_returnsBalance() throws Exception {
        User buyer = createUser("buyer", "buyer@example.com");
        User debtor = createUser("debtor", "debtor@example.com");
        Group group = createGroup("Trip");
        addMember(group, buyer, GroupRole.MEMBER);
        addMember(group, debtor, GroupRole.MEMBER);
        createBillWithBalance(group, buyer, debtor, new BigDecimal("100"));

        mockMvc.perform(get("/groups/{groupId}/balance", group.getId())
                        .with(user(buyer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalPaid").value(100))
                .andExpect(jsonPath("$.totalOwed").value(0))
                .andExpect(jsonPath("$.netBalance").value(100));

        mockMvc.perform(get("/groups/{groupId}/balance", group.getId())
                        .with(user(debtor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalPaid").value(0))
                .andExpect(jsonPath("$.totalOwed").value(100))
                .andExpect(jsonPath("$.netBalance").value(-100));
    }

    @Test
    void getMyGroupBalance_asNonMember_returnsForbidden() throws Exception {
        User member = createUser("member", "member@example.com");
        User outsider = createUser("outsider", "outsider@example.com");
        Group group = createGroup("Trip");
        addMember(group, member, GroupRole.MEMBER);

        mockMvc.perform(get("/groups/{groupId}/balance", group.getId())
                        .with(user(outsider)))
                .andExpect(status().isForbidden());
    }

    @Test
    void getMyGroupSettlements_asMember_returnsSettlements() throws Exception {
        User buyer = createUser("buyer", "buyer@example.com");
        User debtor = createUser("debtor", "debtor@example.com");
        Group group = createGroup("Trip");
        addMember(group, buyer, GroupRole.MEMBER);
        addMember(group, debtor, GroupRole.MEMBER);
        createBillWithBalance(group, buyer, debtor, new BigDecimal("100"));

        mockMvc.perform(get("/groups/{groupId}/settlements", group.getId())
                        .with(user(buyer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].counterparty.userId").value(debtor.getId()))
                .andExpect(jsonPath("$[0].amount").value(100))
                .andExpect(jsonPath("$[0].direction").value("CREDIT"));
    }

    @Test
    void getMyGroupSettlements_asNonMember_returnsForbidden() throws Exception {
        User member = createUser("member", "member@example.com");
        User outsider = createUser("outsider", "outsider@example.com");
        Group group = createGroup("Trip");
        addMember(group, member, GroupRole.MEMBER);

        mockMvc.perform(get("/groups/{groupId}/settlements", group.getId())
                        .with(user(outsider)))
                .andExpect(status().isForbidden());
    }

    @Test
    void getSimplifiedGroupSettlements_chain_returnsDirectTransfer() throws Exception {
        User alice = createUser("alice", "alice@example.com");
        User bob = createUser("bob", "bob@example.com");
        User carol = createUser("carol", "carol@example.com");
        Group group = createGroup("Trip");
        addMember(group, alice, GroupRole.MEMBER);
        addMember(group, bob, GroupRole.MEMBER);
        addMember(group, carol, GroupRole.MEMBER);
        createBillWithBalance(group, bob, alice, new BigDecimal("30"));
        createBillWithBalance(group, carol, bob, new BigDecimal("30"));

        mockMvc.perform(get("/groups/{groupId}/simplified-settlements", group.getId())
                        .with(user(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].debtor.userId").value(alice.getId()))
                .andExpect(jsonPath("$[0].creditor.userId").value(carol.getId()))
                .andExpect(jsonPath("$[0].amount").value(30));
    }

    @Test
    void getSimplifiedGroupSettlements_asNonMember_returnsForbidden() throws Exception {
        User member = createUser("member", "member@example.com");
        User outsider = createUser("outsider", "outsider@example.com");
        Group group = createGroup("Trip");
        addMember(group, member, GroupRole.MEMBER);

        mockMvc.perform(get("/groups/{groupId}/simplified-settlements", group.getId())
                        .with(user(outsider)))
                .andExpect(status().isForbidden());
    }

    @Test
    void getSimplifiedGroupSettlements_missingGroup_returnsNotFound() throws Exception {
        User member = createUser("member", "member@example.com");

        mockMvc.perform(get("/groups/{groupId}/simplified-settlements", 999999L)
                        .with(user(member)))
                .andExpect(status().isNotFound());
    }

    @Test
    void deleteGroup_withHistoricalPayments_deletesOnlyThatGroupsPayments() throws Exception {
        User admin = createUser("admin", "admin@example.com");
        User debtor = createUser("debtor", "debtor@example.com");
        Group group = createGroup("Trip");
        Group otherGroup = createGroup("Other");
        addMember(group, admin, GroupRole.ADMIN);
        addMember(group, debtor, GroupRole.MEMBER);
        addMember(otherGroup, admin, GroupRole.ADMIN);
        addMember(otherGroup, debtor, GroupRole.MEMBER);
        createBillWithBalance(group, admin, debtor, new BigDecimal("100"));
        createBillWithBalance(otherGroup, admin, debtor, new BigDecimal("50"));
        createPaymentWithBalance(group, debtor, admin, new BigDecimal("100"));
        var otherPayment = createPaymentWithBalance(otherGroup, debtor, admin, new BigDecimal("50"));

        mockMvc.perform(delete("/groups/{groupId}", group.getId())
                        .with(user(admin)))
                .andExpect(status().isOk());

        assertThat(groupRepository.findById(group.getId())).isEmpty();
        assertThat(paymentRepository.findByGroupIdOrderByDateDescIdDesc(group.getId(),
                org.springframework.data.domain.Pageable.unpaged()).getContent()).isEmpty();
        assertThat(paymentRepository.findById(otherPayment.getId())).isPresent();
    }

    @Test
    void deleteGroup_withForceAndPendingDebt_alsoDeletesPayments() throws Exception {
        User admin = createUser("admin", "admin@example.com");
        User debtor = createUser("debtor", "debtor@example.com");
        Group group = createGroup("Trip");
        addMember(group, admin, GroupRole.ADMIN);
        addMember(group, debtor, GroupRole.MEMBER);
        createBillWithBalance(group, admin, debtor, new BigDecimal("100"));
        var payment = createPaymentWithBalance(group, debtor, admin, new BigDecimal("40"));

        mockMvc.perform(delete("/groups/{groupId}", group.getId())
                        .with(user(admin))
                        .param("force", "true"))
                .andExpect(status().isOk());

        assertThat(groupRepository.findById(group.getId())).isEmpty();
        assertThat(paymentRepository.findById(payment.getId())).isEmpty();
    }

    @Test
    void leaveGroup_simplifiedCreditor_createsPersonalBillAndAutomaticGroupPayment() throws Exception {
        User alice = createUser("alice", "alice@example.com");
        User bob = createUser("bob", "bob@example.com");
        User carol = createUser("carol", "carol@example.com");
        Group group = createGroup("XX");
        addMember(group, alice, GroupRole.ADMIN);
        addMember(group, bob, GroupRole.MEMBER);
        addMember(group, carol, GroupRole.MEMBER);
        createBillWithBalance(group, bob, alice, new BigDecimal("30"));
        createBillWithBalance(group, carol, bob, new BigDecimal("30"));
        createBillWithBalance(group, alice, carol, new BigDecimal("10"));

        mockMvc.perform(delete("/groups/leave/{groupId}", group.getId())
                        .with(user(carol)))
                .andExpect(status().isOk());

        assertThat(balanceService.getSimplifiedGroupSettlements(group.getId())).isEmpty();
        var personalBills = billRepository.findAll().stream().filter(bill -> bill.getGroup() == null).toList();
        assertThat(personalBills).hasSize(1);
        assertThat(personalBills.getFirst().getDescription()).isEqualTo("Trasferimento da XX");
        assertThat(personalBills.getFirst().getNotes()).isEqualTo("alice deve 20 a carol");
        assertThat(personalBills.getFirst().getAmount()).isEqualByComparingTo("20");
        assertThat(personalBills.getFirst().getBuyer().getId()).isEqualTo(carol.getId());
        var payments = paymentRepository.findByPayerIdAndPayeeIdAndGroupId(
                alice.getId(), carol.getId(), group.getId());
        assertThat(payments).hasSize(1);
        assertThat(payments.getFirst().getAmount()).isEqualByComparingTo("20");
        assertThat(payments.getFirst().getNotes()).isEqualTo("trasferimento su conto personale");
        assertThat(balanceService.getDebtBetween(alice.getId(), carol.getId(), null))
                .isEqualByComparingTo("20");
        assertThat(balanceService.getUserBalance(alice.getId())).isEqualByComparingTo("-20");
        assertThat(balanceService.getUserBalance(bob.getId())).isEqualByComparingTo("0");
        assertThat(balanceService.getUserBalance(carol.getId())).isEqualByComparingTo("20");
    }

    @Test
    void leaveGroup_simplifiedCreditor_createsAllRequiredTransfers() throws Exception {
        User alice = createUser("alice", "alice@example.com");
        User bob = createUser("bob", "bob@example.com");
        User carol = createUser("carol", "carol@example.com");
        Group group = createGroup("YY");
        addMember(group, alice, GroupRole.ADMIN);
        addMember(group, bob, GroupRole.MEMBER);
        addMember(group, carol, GroupRole.MEMBER);
        createBillWithBalance(group, carol, alice, new BigDecimal("10"));
        createBillWithBalance(group, alice, bob, new BigDecimal("5"));
        createBillWithBalance(group, carol, bob, new BigDecimal("5"));

        mockMvc.perform(delete("/groups/leave/{groupId}", group.getId())
                        .with(user(carol)))
                .andExpect(status().isOk());

        var personalBills = billRepository.findAll().stream().filter(bill -> bill.getGroup() == null).toList();
        assertThat(personalBills).hasSize(2);
        assertThat(personalBills).anyMatch(bill -> bill.getDescription().equals("Trasferimento da YY")
                && bill.getNotes().equals("alice deve 5 a carol")
                && bill.getAmount().compareTo(new BigDecimal("5")) == 0);
        assertThat(personalBills).anyMatch(bill -> bill.getDescription().equals("Trasferimento da YY")
                && bill.getNotes().equals("bob deve 10 a carol")
                && bill.getAmount().compareTo(new BigDecimal("10")) == 0);
        assertThat(paymentRepository.findByPayerIdAndPayeeIdAndGroupId(
                alice.getId(), carol.getId(), group.getId())).hasSize(1);
        assertThat(paymentRepository.findByPayerIdAndPayeeIdAndGroupId(
                bob.getId(), carol.getId(), group.getId())).hasSize(1);
        assertThat(balanceService.getDebtBetween(alice.getId(), carol.getId(), null))
                .isEqualByComparingTo("5");
        assertThat(balanceService.getDebtBetween(bob.getId(), carol.getId(), null))
                .isEqualByComparingTo("10");
        assertThat(balanceService.getSimplifiedGroupSettlements(group.getId())).isEmpty();
    }

    @Test
    void leaveGroup_balancedUser_createsNothingAndBalancedGroupCanBeDeleted() throws Exception {
        User alice = createUser("alice", "alice@example.com");
        User bob = createUser("bob", "bob@example.com");
        User carol = createUser("carol", "carol@example.com");
        Group group = createGroup("Cycle");
        addMember(group, alice, GroupRole.ADMIN);
        addMember(group, bob, GroupRole.MEMBER);
        addMember(group, carol, GroupRole.MEMBER);
        createBillWithBalance(group, bob, alice, new BigDecimal("10"));
        createBillWithBalance(group, carol, bob, new BigDecimal("10"));
        createBillWithBalance(group, alice, carol, new BigDecimal("10"));

        mockMvc.perform(delete("/groups/leave/{groupId}", group.getId())
                        .with(user(bob)))
                .andExpect(status().isOk());

        assertThat(billRepository.findAll().stream()
                .filter(bill -> bill.getDescription().startsWith("Trasferimento da "))).isEmpty();
        assertThat(paymentRepository.findAll()).isEmpty();
        assertThat(balanceService.getSimplifiedGroupSettlements(group.getId())).isEmpty();
        assertThat(balanceService.getDebtBetween(alice.getId(), bob.getId(), null))
                .isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(balanceService.getDebtBetween(bob.getId(), carol.getId(), null))
                .isEqualByComparingTo(BigDecimal.ZERO);

        mockMvc.perform(delete("/groups/{groupId}", group.getId())
                        .with(user(alice)))
                .andExpect(status().isOk());
        assertThat(groupRepository.findById(group.getId())).isEmpty();
    }

    @Test
    void leaveGroup_lastMember_alsoDeletesHistoricalPayments() throws Exception {
        User admin = createUser("admin", "admin@example.com");
        User debtor = createUser("debtor", "debtor@example.com");
        Group group = createGroup("Trip");
        addMember(group, admin, GroupRole.ADMIN);
        addMember(group, debtor, GroupRole.MEMBER);
        createBillWithBalance(group, admin, debtor, new BigDecimal("100"));
        var payment = createPaymentWithBalance(group, debtor, admin, new BigDecimal("100"));

        mockMvc.perform(delete("/groups/leave/{groupId}", group.getId())
                        .with(user(debtor)))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/groups/leave/{groupId}", group.getId())
                        .with(user(admin)))
                .andExpect(status().isOk());

        assertThat(groupRepository.findById(group.getId())).isEmpty();
        assertThat(paymentRepository.findById(payment.getId())).isEmpty();
    }

    @Test
    void leaveGroup_lastMember_deletesGroup() throws Exception {
        User admin = createUser("admin", "admin@example.com");
        Group group = createGroup("Trip");
        addMember(group, admin, GroupRole.ADMIN);

        mockMvc.perform(delete("/groups/leave/{groupId}", group.getId())
                        .with(user(admin)))
                .andExpect(status().isOk());

        assertThat(groupRepository.findById(group.getId())).isEmpty();
    }

    @Test
    void createGroup_asFriends_returnsOk() throws Exception {
        User admin = createUser("admin", "admin@example.com");
        User friend = createUser("friend", "friend@example.com");
        addFriendship(admin, friend);

        mockMvc.perform(post("/groups/create")
                        .with(user(admin))
                        .param("name", "Trip")
                        .param("description", "Test trip")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("[" + friend.getId() + "]"))
                .andExpect(status().isOk());
    }

    @Test
    void createGroup_withNonFriend_returnsBadRequest() throws Exception {
        User admin = createUser("admin", "admin@example.com");
        User stranger = createUser("stranger", "stranger@example.com");

        mockMvc.perform(post("/groups/create")
                        .with(user(admin))
                        .param("name", "Trip")
                        .param("description", "Test trip")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("[" + stranger.getId() + "]"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getGroup_asMember_returnsOk() throws Exception {
        User member = createUser("member", "member@example.com");
        Group group = createGroup("Trip");
        addMember(group, member, GroupRole.MEMBER);

        mockMvc.perform(get("/groups/{groupId}", group.getId())
                        .with(user(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groupId").value(group.getId()));
    }

    @Test
    void getGroupsByUser_returnsGroups() throws Exception {
        User member = createUser("member", "member@example.com");
        Group group = createGroup("Trip");
        addMember(group, member, GroupRole.MEMBER);

        mockMvc.perform(get("/groups")
                        .with(user(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].groupId").value(group.getId()));
    }

    @Test
    void getGroupsByUser_pagination_returnsPagedResults() throws Exception {
        User member = createUser("member", "member@example.com");
        addMember(createGroup("Trip 1"), member, GroupRole.MEMBER);
        addMember(createGroup("Trip 2"), member, GroupRole.MEMBER);
        addMember(createGroup("Trip 3"), member, GroupRole.MEMBER);

        mockMvc.perform(get("/groups")
                        .with(user(member))
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));
    }

    @Test
    void getGroupsByUser_orderedByLastActivity() throws Exception {
        User member = createUser("member", "member@example.com");
        User debtor = createUser("debtor", "debtor@example.com");

        // A: creato 10 giorni fa, ultima spesa 2 giorni fa -> attività 2 giorni fa
        Group gruppoA = createGroup("A", LocalDate.now().minusDays(10));
        // B: creato 5 giorni fa, nessuna spesa -> attività 5 giorni fa
        Group gruppoB = createGroup("B", LocalDate.now().minusDays(5));
        // C: creato ieri, nessuna spesa -> attività ieri (deve competere con le spese)
        Group gruppoC = createGroup("C", LocalDate.now().minusDays(1));
        for (Group g : List.of(gruppoA, gruppoB, gruppoC)) {
            addMember(g, member, GroupRole.MEMBER);
            addMember(g, debtor, GroupRole.MEMBER);
        }

        Bill billA = createBill(gruppoA, member, debtor, new BigDecimal("10"));
        billA.setDate(LocalDate.now().minusDays(2));
        billRepository.save(billA);
        Bill billB = createBill(gruppoB, member, debtor, new BigDecimal("20"));
        billB.setDate(LocalDate.now().minusDays(9)); // spesa vecchia: non supera la creazione
        billRepository.save(billB);

        // Atteso: C (creato ieri), A (spesa 2 giorni fa), B (creato 5 giorni fa)
        mockMvc.perform(get("/groups")
                        .with(user(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].groupId").value(gruppoC.getId()))
                .andExpect(jsonPath("$.content[1].groupId").value(gruppoA.getId()))
                .andExpect(jsonPath("$.content[2].groupId").value(gruppoB.getId()));
    }

    @Test
    void addUsersToGroup_asMemberWithFriends_returnsOk() throws Exception {
        User member = createUser("member", "member@example.com");
        User friend = createUser("friend", "friend@example.com");
        Group group = createGroup("Trip");
        addMember(group, member, GroupRole.MEMBER);
        addFriendship(member, friend);

        mockMvc.perform(post("/groups/addUsers/{groupId}", group.getId())
                        .with(user(member))
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("[" + friend.getId() + "]"))
                .andExpect(status().isOk());
    }

    @Test
    void addUsersToGroup_withNonFriend_returnsBadRequest() throws Exception {
        User member = createUser("member", "member@example.com");
        User stranger = createUser("stranger", "stranger@example.com");
        Group group = createGroup("Trip");
        addMember(group, member, GroupRole.MEMBER);

        mockMvc.perform(post("/groups/addUsers/{groupId}", group.getId())
                        .with(user(member))
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("[" + stranger.getId() + "]"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createGuest_asAdmin_returnsGuestWithoutCredentials() throws Exception {
        User admin = createUser("admin", "admin@example.com");
        Group group = createGroup("Trip");
        addMember(group, admin, GroupRole.ADMIN);

        mockMvc.perform(post("/groups/{groupId}/guests", group.getId())
                        .with(user(admin))
                        .param("name", "Mario"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("Mario"))
                .andExpect(jsonPath("$.email").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.guest").value(true))
                .andExpect(jsonPath("$.role").value("MEMBER"));
    }

    @Test
    void transferGuest_mergesBillParticipationAndBalances() throws Exception {
        User admin = createUser("admin", "admin@example.com");
        User other = createUser("other", "other@example.com");
        Group group = createGroup("Trip");
        addMember(group, admin, GroupRole.ADMIN);
        addMember(group, other, GroupRole.MEMBER);
        GroupMemberDTO guestDto = groupService.createGuest(group.getId(), "Ospite", admin.getId());
        User guest = userRepository.findById(guestDto.getUserId()).orElseThrow();
        Bill bill = billService.createBill("Cena", new BigDecimal("100"), "", guest, group,
                Map.of(admin, new BigDecimal("40"), other, new BigDecimal("60")), List.of());

        mockMvc.perform(post("/groups/{groupId}/guests/{guestId}/transfer", group.getId(), guest.getId())
                        .with(user(admin))
                        .param("targetUserId", admin.getId().toString()))
                .andExpect(status().isOk());

        assertThat(bill.getBuyer().getId()).isEqualTo(admin.getId());
        assertThat(transactionRepository.findByBill_Id(bill.getId())).hasSize(2)
                .anyMatch(t -> t.getUser().getId().equals(admin.getId())
                        && t.getAmount().compareTo(new BigDecimal("60")) == 0)
                .anyMatch(t -> t.getUser().getId().equals(other.getId())
                        && t.getAmount().compareTo(new BigDecimal("-60")) == 0);
        assertThat(balanceService.getDetailedGroupBalance(admin.getId(), group.getId()).getNetBalance())
                .isEqualByComparingTo("60");
        assertThat(balanceService.getDetailedGroupBalance(other.getId(), group.getId()).getNetBalance())
                .isEqualByComparingTo("-60");
        assertThat(guest.isDeleted()).isTrue();

        mockMvc.perform(get("/groups/{groupId}/members", group.getId()).with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void transferGuest_reassignsPayments() throws Exception {
        User admin = createUser("admin", "admin@example.com");
        User target = createUser("target", "target@example.com");
        Group group = createGroup("Trip");
        addMember(group, admin, GroupRole.ADMIN);
        addMember(group, target, GroupRole.MEMBER);
        GroupMemberDTO guestDto = groupService.createGuest(group.getId(), "Ospite", admin.getId());
        User guest = userRepository.findById(guestDto.getUserId()).orElseThrow();
        createBillWithBalance(group, admin, guest, new BigDecimal("100"));
        var payment = createPaymentWithBalance(group, guest, admin, new BigDecimal("40"));

        mockMvc.perform(post("/groups/{groupId}/guests/{guestId}/transfer", group.getId(), guest.getId())
                        .with(user(admin))
                        .param("targetUserId", target.getId().toString()))
                .andExpect(status().isOk());

        assertThat(payment.getPayer().getId()).isEqualTo(target.getId());
        assertThat(balanceService.getDetailedGroupBalance(target.getId(), group.getId()).getTotalOwed())
                .isEqualByComparingTo("60");
        assertThat(balanceService.getDetailedGroupBalance(admin.getId(), group.getId()).getNetBalance())
                .isEqualByComparingTo("60");
    }

    @Test
    void transferGuest_removesPaymentsThatBecomeSelfPayments() throws Exception {
        User admin = createUser("admin", "admin@example.com");
        Group group = createGroup("Trip");
        addMember(group, admin, GroupRole.ADMIN);
        GroupMemberDTO guestDto = groupService.createGuest(group.getId(), "Ospite", admin.getId());
        User guest = userRepository.findById(guestDto.getUserId()).orElseThrow();
        Bill bill = createBillWithBalance(group, admin, guest, new BigDecimal("100"));
        createPaymentWithBalance(group, guest, admin, new BigDecimal("40"));

        mockMvc.perform(post("/groups/{groupId}/guests/{guestId}/transfer", group.getId(), guest.getId())
                        .with(user(admin))
                        .param("targetUserId", admin.getId().toString()))
                .andExpect(status().isOk());

        assertThat(paymentRepository.findByGroupIdOrderByDateAscIdAsc(group.getId())).isEmpty();
        assertThat(transactionRepository.findByBill_Id(bill.getId())).hasSize(1)
                .allMatch(t -> t.getUser().getId().equals(admin.getId())
                        && t.getAmount().compareTo(BigDecimal.ZERO) == 0);
        var balance = balanceService.getDetailedGroupBalance(admin.getId(), group.getId());
        assertThat(balance.getTotalPaid()).isEqualByComparingTo("100");
        assertThat(balance.getTotalOwed()).isEqualByComparingTo("100");
        assertThat(balance.getNetBalance()).isEqualByComparingTo("0");
        assertThat(balanceService.getSimplifiedGroupSettlements(group.getId())).isEmpty();
    }

    private void addFriendship(User user1, User user2) {
        Friendship friendship = new Friendship();
        friendship.setUser1(user1);
        friendship.setUser2(user2);
        friendship.setUserToBeConfirmed(user2);
        friendship.setStato(StatoAmicizia.ACCETTATA);
        friendship.setDataRichiesta(java.time.LocalDateTime.now());
        friendship.setMessaggio("");
        friendshipRepository.save(friendship);
    }

    private User createUser(String username, String email) {
        User user = new User();
        user.setUsername(username);
        user.setEmail(email);
        user.setPassword("password");
        user.setRegDate(LocalDate.now());
        return userRepository.save(user);
    }

    private Group createGroup(String name) {
        return createGroup(name, LocalDate.now());
    }

    private Group createGroup(String name, LocalDate creationDate) {
        Group group = new Group();
        group.setName(name);
        group.setDescription("Test group");
        group.setCreationDate(creationDate);
        return groupRepository.save(group);
    }

    private void addMember(Group group, User user, GroupRole role) {
        UserGroup userGroup = new UserGroup();
        userGroup.setUser(user);
        userGroup.setGroup(group);
        userGroup.setDataIngresso(LocalDate.now());
        userGroup.setRole(role);
        userGroupRepository.save(userGroup);
    }

    private it.javaWS.models.entities.Payment createPaymentWithBalance(Group group, User payer, User payee,
            BigDecimal amount) {
        var payment = new it.javaWS.models.entities.Payment();
        payment.setPayer(payer);
        payment.setPayee(payee);
        payment.setGroup(group);
        payment.setAmount(amount);
        payment.setDate(LocalDate.now());
        payment = paymentRepository.save(payment);
        balanceService.applyPayment(payment);
        return payment;
    }

    private Bill createBill(Group group, User buyer, User debtor, BigDecimal amount) {
        Bill bill = new Bill();
        bill.setDescription("Test bill");
        bill.setAmount(amount);
        bill.setDate(LocalDate.now());
        bill.setNotes("");
        bill.setBuyer(buyer);
        bill.setGroup(group);
        bill = billRepository.save(bill);

        Transaction buyerTransaction = new Transaction();
        buyerTransaction.setUser(buyer);
        buyerTransaction.setBill(bill);
        buyerTransaction.setGroup(group);
        buyerTransaction.setAmount(amount);
        transactionRepository.save(buyerTransaction);

        Transaction debtorTransaction = new Transaction();
        debtorTransaction.setUser(debtor);
        debtorTransaction.setBill(bill);
        debtorTransaction.setGroup(group);
        debtorTransaction.setAmount(amount.negate());
        transactionRepository.save(debtorTransaction);

        return bill;
    }

    private Bill createBillWithBalance(Group group, User buyer, User debtor, BigDecimal amount) {
        Bill bill = createBill(group, buyer, debtor, amount);
        balanceService.applyBill(bill);
        return bill;
    }
}
