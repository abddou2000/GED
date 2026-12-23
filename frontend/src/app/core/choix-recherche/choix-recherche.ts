import { Component, computed, effect, input, model, signal, untracked } from '@angular/core';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatAutocompleteModule } from '@angular/material/autocomplete';
import { MatIconModule } from '@angular/material/icon';
import { filtrerParMots } from './filtrer-par-mots';

/** Un élément proposé. `chemin` (dossiers) : le chemin complet, affiché et cherché à la place du nom. */
export interface OptionChoix {
  id: string;
  name: string;
  chemin?: string | null;
  /** Vrai : reste en tête de liste (« Racine »), hors du tri. */
  enTete?: boolean;
}

/** Libellé affiché et cherché : le chemin complet quand il est connu. */
export function libelleOption(o: OptionChoix): string {
  return o.chemin || o.name;
}

/**
 * Choix dans une liste avec recherche (remarques MMED du 23/12/2026) : on tape
 * une partie du nom ou du chemin, la liste se réduit. Sert au déplacement d'un
 * dossier, au déplacement et au rattachement d'un document, et aux filtres de
 * la liste des documents.
 *
 * <p>Les dossiers s'affichent par leur chemin complet, le dernier élément en
 * gras : deux dossiers « 2025 » ne se confondent plus.</p>
 *
 * <p>`valeur` ne change qu'au choix d'une ligne ou à l'effacement : taper ne
 * choisit rien, et refermer la liste sans choisir rend le choix précédent.</p>
 */
@Component({
  selector: 'app-choix-recherche',
  imports: [ReactiveFormsModule, MatAutocompleteModule, MatIconModule],
  template: `
    <div class="champ" [class.rempli]="!!valeur()" matAutocompleteOrigin #origine="matAutocompleteOrigin">
      <mat-icon svgIcon="search" class="loupe"></mat-icon>
      <input type="text" autocomplete="off" [attr.aria-label]="libelle()" [placeholder]="invite()"
             [title]="titre()" [formControl]="texte" [matAutocomplete]="liste"
             [matAutocompleteConnectedTo]="origine" (click)="toutSelectionner($event)">
      @if (valeur()) {
        <button type="button" class="effacer" (click)="effacer()" [attr.aria-label]="'Effacer : ' + libelle()">
          <mat-icon svgIcon="close"></mat-icon>
        </button>
      }
    </div>
    <mat-autocomplete #liste="matAutocomplete" class="liste-choix" [displayWith]="afficher" [panelWidth]="largeurListe()"
                      [autoActiveFirstOption]="true" (closed)="refermee()">
      @for (o of affichees(); track o.id) {
        <mat-option [value]="o"><span class="parents">{{ parents(o) }}</span><span class="nom">{{ o.name }}</span></mat-option>
      } @empty {
        <mat-option disabled class="aucun">{{ options().length ? 'Aucun résultat' : 'Aucun élément' }}</mat-option>
      }
      @if (reste() > 0) {
        <mat-option disabled class="aucun">… {{ reste() }} de plus : tapez pour préciser</mat-option>
      }
    </mat-autocomplete>`,
  styles: [`
    :host { display: block; min-width: 0; }
    .champ { display: flex; align-items: center; gap: 6px; height: 38px; padding: 0 8px 0 10px; box-sizing: border-box;
             border: 1px solid var(--line, #d9dee7); border-radius: 8px; background: var(--surface-0, #fff); }
    .champ:focus-within { border-color: var(--primary); box-shadow: 0 0 0 2px color-mix(in srgb, var(--primary) 18%, transparent); }
    .champ.rempli { border-color: var(--primary); }
    .champ input { flex: 1 1 auto; min-width: 0; height: 100%; padding: 0; border: 0; outline: 0; background: transparent;
                   font: inherit; font-size: 14px; color: var(--ink); text-overflow: ellipsis; }
    .champ input::placeholder { color: var(--ink-soft); opacity: 1; }
    .loupe { flex: 0 0 18px; width: 18px; height: 18px; font-size: 18px; color: var(--ink-soft); }
    .effacer { display: inline-flex; padding: 4px; border: 0; border-radius: 6px; background: transparent;
               color: var(--ink-soft); cursor: pointer; }
    .effacer:hover { background: var(--surface, #f4f6fa); color: var(--ink); }
    .effacer mat-icon { width: 16px; height: 16px; font-size: 16px; }
    .parents { color: var(--ink-soft); }
    .nom { font-weight: 600; }
  `],
})
export class ChoixRecherche {
  /** Lignes affichées au plus : au-delà, taper pour préciser. */
  static readonly MAXIMUM = 200;

  readonly options = input<OptionChoix[]>([]);
  /** Nom du champ, lu par les lecteurs d'écran. */
  readonly libelle = input.required<string>();
  readonly invite = input('Tapez pour chercher…');
  /** Largeur de la liste (CSS) ; vide : celle du champ. */
  readonly largeurListe = input<string>('');
  /** Identifiant choisi, `null` sans choix. */
  readonly valeur = model<string | null>(null);

  protected readonly texte = new FormControl<string | OptionChoix>('', { nonNullable: true });
  private readonly filtre = signal('');

  /** Triées par libellé (les nombres dans l'ordre : 2 avant 12), les entrées de tête d'abord. */
  private readonly triees = computed(() => [...this.options()].sort((a, b) =>
    Number(!!b.enTete) - Number(!!a.enTete)
    || libelleOption(a).localeCompare(libelleOption(b), 'fr', { numeric: true, sensitivity: 'base' })));
  private readonly filtrees = computed(() => filtrerParMots(this.triees(), this.filtre(), libelleOption));
  protected readonly affichees = computed(() => this.filtrees().slice(0, ChoixRecherche.MAXIMUM));
  protected readonly reste = computed(() => this.filtrees().length - this.affichees().length);
  protected readonly choisie = computed(() => this.options().find(o => o.id === this.valeur()) ?? null);
  /** Info-bulle : le libellé entier, qu'un champ étroit coupe. */
  protected readonly titre = computed(() => { const c = this.choisie(); return c ? libelleOption(c) : ''; });

  constructor() {
    this.texte.valueChanges.pipe(takeUntilDestroyed()).subscribe(v => {
      if (v == null || typeof v === 'string') { this.filtre.set(v ?? ''); return; }
      this.filtre.set('');
      this.valeur.set(v.id);
    });
    // Choix venu d'ailleurs (URL, remise à zéro) ou liste arrivée après lui : le champ suit.
    effect(() => { this.choisie(); untracked(() => this.retablir()); });
  }

  protected readonly afficher = (o: OptionChoix | string | null): string =>
    o == null ? '' : typeof o === 'string' ? o : libelleOption(o);

  /** Début du chemin, avant le nom du dossier. */
  protected parents(o: OptionChoix): string {
    const l = libelleOption(o);
    return l !== o.name && l.endsWith(o.name) ? l.slice(0, -o.name.length) : '';
  }

  /** Clic sur un choix déjà fait : son texte est sélectionné, taper lance aussitôt une autre recherche. */
  protected toutSelectionner(e: Event): void {
    if (typeof this.texte.value !== 'string') (e.target as HTMLInputElement).select();
  }

  /** Retire le choix et vide le champ (la croix, ou l'écran qui vient de prendre le choix en compte). */
  effacer(): void {
    this.valeur.set(null);
    this.retablir();
  }

  /** Liste refermée : champ vidé, le choix est retiré ; sinon il est rétabli. */
  protected refermee(): void {
    const v = this.texte.value;
    if (typeof v !== 'string') return;
    if (!v.trim() && this.valeur()) this.valeur.set(null);
    this.retablir();
  }

  private retablir(): void {
    const c = this.choisie();
    if (this.texte.value !== (c ?? '')) this.texte.setValue(c ?? '', { emitEvent: false });
    this.filtre.set('');
  }
}
