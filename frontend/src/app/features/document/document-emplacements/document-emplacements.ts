import { Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { Observable, of, switchMap } from 'rxjs';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatTooltipModule } from '@angular/material/tooltip';
import { DocumentService } from '../document.service';
import { DocumentItem, Ref } from '../document.model';
import { WorkspaceService } from '../../workspace/workspace.service';
import { dossiersDeLEspace } from '../../workspace/workspace.model';
import { NotifyService } from '../../../core/notify.service';
import { ChoixRecherche, OptionChoix, libelleOption } from '../../../core/choix-recherche/choix-recherche';

/**
 * Emplacements d'un document (§4.3.5, §4.3.6, §12.4, §12.5 ; ANO-F-014) :
 * dossier principal et rattachements.
 *
 * <p>La fiche montrait les rattachements sans pouvoir en ajouter ni en
 * retirer, et un document ne se déplaçait qu'en changeant de type. Ce bloc
 * sert les trois opérations de l'API : déplacer vers un dossier choisi
 * (PATCH /emplacement : Déplacer sur le document, Déposer sur la
 * destination), rattacher à un dossier de plus (POST /rattachements) et
 * retirer un rattachement (DELETE /rattachements/{noeud}), ces deux derniers
 * avec Modifier. Les dossiers proposés sont ceux que l'appelant voit ; le
 * serveur revérifie chaque droit.</p>
 *
 * <p>Les dossiers s'affichent et se cherchent par leur chemin complet (remarque
 * MMED du 23/12/2026) : plusieurs portent le même nom (« 2025 »).</p>
 *
 * <p>Espace d'échange (D12, ANO-F-027) : sans Déplacer, le membre qui peut
 * Déposer range le document dans un autre dossier du même espace d'échange,
 * comme le serveur l'accepte ; seuls ces dossiers lui sont proposés.</p>
 */
@Component({
  selector: 'app-document-emplacements',
  imports: [MatButtonModule, MatIconModule, MatTooltipModule, ChoixRecherche],
  template: `
    <div class="card emplacements">
      <div class="bloc-tete"><mat-icon svgIcon="folder"></mat-icon><span>Emplacements</span></div>
      <dl class="ligne">
        <dt>Dossier principal</dt>
        <dd class="principal">{{ cheminDe(doc().workspace) }}</dd>
      </dl>
      @if (peutDeplacer()) {
        <div class="action">
          <app-choix-recherche class="destination" libelle="Dossier de destination" invite="Déplacer vers… (tapez pour chercher)"
                               [options]="destinations()" [(valeur)]="destination"></app-choix-recherche>
          <button mat-stroked-button type="button" class="deplacer" [disabled]="!destination() || enCours()" (click)="deplacer()">
            <mat-icon svgIcon="folder-open"></mat-icon> Déplacer
          </button>
        </div>
      }

      <dl class="ligne"><dt>Rattaché aussi à</dt><dd></dd></dl>
      @if (doc().rattachements?.length) {
        <ul class="liste">
          @for (r of doc().rattachements; track r.id) {
            <li>
              <span>{{ cheminDe(r) }}</span>
              @if (peutRattacher()) {
                <button mat-icon-button type="button" class="detacher" (click)="detacher(r)" [disabled]="enCours()"
                        matTooltip="Retirer ce rattachement (le document reste dans ses autres emplacements)"
                        [attr.aria-label]="'Retirer le rattachement ' + r.label">
                  <mat-icon svgIcon="delete"></mat-icon>
                </button>
              }
            </li>
          }
        </ul>
      } @else {
        <p class="etat">Aucun rattachement.</p>
      }
      @if (peutRattacher()) {
        <div class="action">
          <app-choix-recherche class="rattachement" libelle="Dossier à rattacher" invite="Rattacher à… (tapez pour chercher)"
                               [options]="dossiersRattachables()" [(valeur)]="cibleRattachement"></app-choix-recherche>
          <button mat-stroked-button type="button" class="rattacher" [disabled]="!cibleRattachement() || enCours()" (click)="rattacher()">
            <mat-icon svgIcon="add"></mat-icon> Rattacher
          </button>
        </div>
      }
    </div>`,
  styles: [`
    .ligne { margin: 0 0 6px; display: flex; gap: 8px; font-size: 13px; }
    .ligne dt { color: var(--ink-soft); }
    .ligne dd { margin: 0; font-weight: 600; color: var(--ink); overflow-wrap: anywhere; }
    .liste { list-style: none; margin: 0 0 8px; padding: 0; }
    .liste li { display: flex; align-items: center; justify-content: space-between; font-size: 13px;
                border-bottom: 1px solid var(--line, #eceff4); }
    .etat { font-size: 13px; color: var(--ink-soft); margin: 0 0 8px; }
    .action { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; margin-bottom: 10px; }
    .action app-choix-recherche { flex: 1 1 260px; }
  `],
})
export class DocumentEmplacements implements OnInit {
  private documents = inject(DocumentService);
  private espaces = inject(WorkspaceService);
  private notify = inject(NotifyService);

  readonly doc = input.required<DocumentItem>();
  /** Document verrouillé ou archivé : aucune écriture (le serveur refuse en 409). */
  readonly lectureSeule = input(false);
  /** La fiche à jour après une opération : l'appelant la recharge. */
  readonly modifie = output<void>();
  /** Dossiers visibles et leurs chemins, une fois reçus : l'en-tête de la fiche les affiche aussi. */
  readonly dossiersConnus = output<OptionChoix[]>();

  dossiers = signal<OptionChoix[]>([]);
  /**
   * Dossiers de l'espace d'échange du document (D12, ANO-F-027) : le membre
   * qui peut Déposer, sans Déplacer, y range le document. `null` hors espace
   * d'échange, ou tant que l'espace n'est pas connu.
   */
  dossiersEchange = signal<OptionChoix[] | null>(null);
  enCours = signal(false);
  readonly destination = signal<string | null>(null);
  readonly cibleRattachement = signal<string | null>(null);

  ngOnInit(): void {
    this.espaces.forSelect().subscribe({
      next: l => { this.dossiers.set(l); this.dossiersConnus.emit(l); },
      error: () => this.dossiers.set([]),
    });
    const dossier = this.doc().workspace?.id;
    if (dossier && !this.peut('DEPLACER') && this.peut('DEPOSER')) this.chargerEspaceEchange(dossier);
  }

  /** Usage de l'espace du document, puis ses dossiers s'il s'agit d'un espace d'échange. */
  private chargerEspaceEchange(dossier: string): void {
    this.espaces.get(dossier).pipe(
      switchMap(w => w.usageEspace === 'ECHANGE' ? this.espaces.tree() : of(null)),
    ).subscribe({
      next: arbre => this.dossiersEchange.set(arbre ? dossiersDeLEspace(arbre, dossier) : null),
      error: () => this.dossiersEchange.set(null),
    });
  }

  private peut(p: string): boolean { return this.doc().permissions?.includes(p) ?? false; }

  /**
   * Déplacer (§12.5) ; à défaut, ranger entre dossiers d'un même espace
   * d'échange avec Déposer, que le serveur accepte (D12, ANO-F-016, ANO-F-027).
   */
  peutDeplacer(): boolean {
    if (this.lectureSeule() || this.doc().supprime) return false;
    return this.peut('DEPLACER') || (this.peut('DEPOSER') && this.dossiersEchange() !== null);
  }
  peutRattacher(): boolean { return !this.lectureSeule() && !this.doc().supprime && this.peut('MODIFIER'); }

  /** Destinations proposées, sans le dossier actuel : tout dossier visible, ou ceux de l'espace d'échange. */
  readonly destinations = computed<OptionChoix[]>(() => {
    const actuel = this.doc().workspace?.id;
    const candidats = this.peut('DEPLACER') ? this.dossiers() : this.dossiersEchange() ?? [];
    return candidats.filter(d => d.id !== actuel);
  });

  /** Ni le dossier principal ni un dossier déjà rattaché. */
  readonly dossiersRattachables = computed<OptionChoix[]>(() => {
    const exclus = new Set([this.doc().workspace?.id, ...(this.doc().rattachements ?? []).map(r => r.id)]);
    return this.dossiers().filter(d => !exclus.has(d.id));
  });

  /** Chemin complet du dossier ; son nom seul tant que la liste n'est pas là, ou hors de vos droits. */
  cheminDe(r: Ref | null | undefined): string {
    if (!r) return '—';
    const d = this.dossiers().find(x => x.id === r.id);
    return d ? libelleOption(d) : r.label;
  }

  deplacer(): void {
    const cible = this.destination();
    if (!cible || this.enCours()) return;
    this.executer(this.documents.deplacer(this.doc().id, cible), 'Document déplacé.', 'Déplacement impossible.',
      () => this.destination.set(null));
  }

  rattacher(): void {
    const cible = this.cibleRattachement();
    if (!cible || this.enCours()) return;
    this.executer(this.documents.rattacher(this.doc().id, cible), 'Document rattaché au dossier.',
      'Rattachement impossible.', () => this.cibleRattachement.set(null));
  }

  detacher(r: Ref): void {
    if (this.enCours()) return;
    this.executer(this.documents.detacher(this.doc().id, r.id), `Rattachement à « ${r.label} » retiré.`,
      'Retrait impossible.');
  }

  private executer(appel: Observable<unknown>, succes: string, echec: string, apres?: () => void): void {
    this.enCours.set(true);
    appel.subscribe({
      next: () => {
        this.enCours.set(false);
        apres?.();
        this.notify.success(succes);
        this.modifie.emit();
      },
      error: e => {
        this.enCours.set(false);
        this.notify.error(e?.error?.detail ?? e?.error?.message ?? echec);
      },
    });
  }
}
