package it.javaWS.models.dto;

import java.time.LocalDate;

import it.javaWS.enums.RelazioneAmicizia;
import it.javaWS.models.entities.UserGroup;
import it.javaWS.models.enums.GroupRole;
import lombok.Data;

@Data
public class GroupMemberDTO {

    private Long userId;
    private String username;
    private String email;
    private GroupRole role;
    private LocalDate dataIngresso;
    // true per gli account eliminati (soft delete): i dati personali sono mascherati
    private boolean deleted;
    private boolean guest;
    // Relazione di amicizia con l'utente autenticato; null per i membri eliminati
    // e per il richiedente stesso, valorizzata dal service
    private RelazioneAmicizia relazione;

    public GroupMemberDTO(UserGroup userGroup) {
        this.userId = userGroup.getUser().getId();
        this.deleted = userGroup.getUser().isDeleted();
        this.guest = userGroup.getUser().isGuest();
        if (this.deleted) {
            this.username = "UtenteEliminato";
            this.email = null;
        } else if (this.guest) {
            this.username = userGroup.getUser().getDisplayName();
            this.email = null;
        } else {
            this.username = userGroup.getUser().getUsername();
            this.email = userGroup.getUser().getEmail();
        }
        this.role = userGroup.getRole();
        this.dataIngresso = userGroup.getDataIngresso();
    }
}
