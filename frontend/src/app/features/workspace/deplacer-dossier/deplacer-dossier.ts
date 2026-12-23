import { Component, computed, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { ChoixRecherche, OptionChoix, libelleOption } from '../../../core/choix-recherche/choix-recherche';
import { messageErreur } from '../../../core/probleme';
import { TreeNode } from '../workspace.model';
import { WorkspaceService } from '../workspace.service';

export interface DonneesDeplacement {
  dossier: TreeNode;
  /** Dossiers visibles, avec leur chemin complet. */
  dossiers: OptionChoix[];
  /** Vrai : la racine est permise (gestion des espaces). */
  racine: boolean;
}

/** Choix « Racine » : aucun dossier parent. */
const RACINE = 'RACINE';

/**
 * « Déplacer sous… » (remarque MMED du 23/12/2026). L'ancien sous-menu listait
 * les noms seuls : « 2025 » ou « PREPARATION » y revenaient plusieurs fois sans
 * qu'on sache lequel choisir. Ici chaque dossier s'affiche par son chemin
 * complet et se cherche en tapant.
 *
 * <p>Ni le dossier lui-même, ni ses sous-dossiers, ni son parent actuel ne sont
 * proposés : le serveur refuserait les premiers, le dernier ne changerait rien.
 * Le serveur revérifie chaque droit.</p>
 */
@Component({
  selector: 'app-deplacer-dossier',
  imports: [MatDialogModule, MatButtonModule, ChoixRecherche],
  template: `
    <h2 mat-dialog-title>Déplacer « {{ data.dossier.name }} »</h2>
    <mat-dialog-content class="corps">
      <p class="actuel">Emplacement actuel : <strong>{{ actuel }}</strong></p>
      <p class="titre-champ">Nouveau dossier parent</p>
      <app-choix-recherche class="destination" libelle="Nouveau dossier parent"
                           invite="Tapez un nom, une année, un numéro…"
                           [options]="destinations" [(valeur)]="cible"></app-choix-recherche>
      @if (nouveau(); as n) { <p class="apres">Nouvel emplacement : <strong>{{ n }}</strong></p> }
      @if (erreur(); as e) { <p class="erreur" role="alert">{{ e }}</p> }
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button type="button" (click)="ref.close(false)">Annuler</button>
      <button mat-flat-button color="primary" type="button" class="confirmer" [disabled]="!cible() || enCours()" (click)="deplacer()">
        {{ enCours() ? 'Déplacement…' : 'Déplacer' }}
      </button>
    </mat-dialog-actions>`,
  styles: [`
    .corps { min-height: 150px; }
    .actuel, .apres { margin: 0 0 14px; font-size: 13.5px; color: var(--ink-soft); overflow-wrap: anywhere; }
    .actuel strong, .apres strong { color: var(--ink); font-weight: 600; }
    .apres { margin: 14px 0 18px; }
    .titre-champ { margin: 0 0 6px; font-size: 13px; font-weight: 600; color: var(--ink); }
    .erreur { margin: 0 0 18px; font-size: 13px; color: var(--danger); }
  `],
})
export class DeplacerDossier {
  protected readonly data = inject<DonneesDeplacement>(MAT_DIALOG_DATA);
  protected readonly ref = inject(MatDialogRef<DeplacerDossier, boolean>);
  private readonly service = inject(WorkspaceService);

  protected readonly cible = signal<string | null>(null);
  protected readonly enCours = signal(false);
  protected readonly erreur = signal<string | null>(null);

  protected readonly actuel = this.libelleDe(this.data.dossier.id) ?? this.data.dossier.name;
  protected readonly destinations: OptionChoix[] = this.construire();
  /** Chemin du dossier une fois déplacé : ce qu'on s'apprête à faire, en clair. */
  protected readonly nouveau = computed(() => {
    const c = this.cible();
    if (!c) return null;
    return c === RACINE ? this.data.dossier.name : `${this.libelleDe(c)} › ${this.data.dossier.name}`;
  });

  private libelleDe(id: string): string | null {
    const d = this.data.dossiers.find(x => x.id === id);
    return d ? libelleOption(d) : null;
  }

  private construire(): OptionChoix[] {
    const { dossier, dossiers, racine } = this.data;
    const exclus = new Set<string>();
    if (dossier.parentId) exclus.add(dossier.parentId);
    const parcourir = (n: TreeNode) => { exclus.add(n.id); (n.children ?? []).forEach(parcourir); };
    parcourir(dossier);
    const liste = dossiers.filter(d => !exclus.has(d.id));
    return racine && dossier.parentId
      ? [{ id: RACINE, name: 'Racine (aucun dossier parent)', enTete: true }, ...liste] : liste;
  }

  protected deplacer(): void {
    const c = this.cible();
    if (!c || this.enCours()) return;
    this.enCours.set(true);
    this.erreur.set(null);
    this.service.move(this.data.dossier.id, c === RACINE ? null : c).subscribe({
      next: () => this.ref.close(true),
      error: e => { this.enCours.set(false); this.erreur.set(messageErreur(e, 'Déplacement impossible.')); },
    });
  }
}
