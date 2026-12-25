import { Component, DoCheck, computed, effect, input, signal, untracked } from '@angular/core';
import { AbstractControl, FormControl, ReactiveFormsModule } from '@angular/forms';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ErrorStateMatcher } from '@angular/material/core';
import { MatAutocompleteModule } from '@angular/material/autocomplete';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { OptionChoix, libelleOption } from './choix-recherche';
import { filtrerParMots } from './filtrer-par-mots';

/**
 * Champ de formulaire à choisir dans une liste, avec recherche (demande MMED du
 * 25/12/2026 pour le type de document) : on tape une partie du nom, la liste se
 * réduit. Même recherche que {@link ChoixRecherche}, qui sert aux filtres ;
 * celui-ci a l'aspect, l'aide et l'erreur des autres champs d'un formulaire.
 *
 * <p>`controle` porte l'identifiant choisi. Il ne change qu'au choix d'une ligne
 * ou quand le champ est vidé : un texte tapé sans choisir rend le choix d'avant.</p>
 */
@Component({
  selector: 'app-champ-recherche',
  imports: [ReactiveFormsModule, MatAutocompleteModule, MatFormFieldModule, MatIconModule, MatInputModule],
  template: `
    <mat-form-field appearance="outline" floatLabel="always" subscriptSizing="dynamic">
      <mat-label>{{ libelle() }}</mat-label>
      <mat-icon matPrefix svgIcon="search" class="loupe"></mat-icon>
      <input matInput type="text" autocomplete="off" [placeholder]="invite()" [formControl]="texte"
             [required]="obligatoire()" [matAutocomplete]="liste" [errorStateMatcher]="etatErreur"
             (click)="toutSelectionner($event)" (blur)="controle().markAsTouched()">
      <mat-autocomplete #liste="matAutocomplete" [displayWith]="afficher" [autoActiveFirstOption]="true" (closed)="refermee()">
        @for (o of filtrees(); track o.id) {
          <mat-option [value]="o">{{ libelleDe(o) }}</mat-option>
        } @empty {
          <mat-option disabled>{{ options().length ? 'Aucun résultat' : 'Aucun élément' }}</mat-option>
        }
      </mat-autocomplete>
      @if (aide()) { <mat-hint>{{ aide() }}</mat-hint> }
      <mat-error>{{ erreur() }}</mat-error>
    </mat-form-field>`,
  styles: [`
    :host { display: block; min-width: 0; }
    mat-form-field { width: 100%; }
    .loupe { width: 18px; height: 18px; font-size: 18px; margin: 0 2px 0 12px; color: var(--ink-soft); }
  `],
})
export class ChampRecherche implements DoCheck {
  readonly controle = input.required<AbstractControl<string | null>>();
  readonly options = input<OptionChoix[]>([]);
  readonly libelle = input.required<string>();
  readonly invite = input('Tapez pour chercher…');
  readonly aide = input('');
  readonly erreur = input('');
  readonly obligatoire = input(false);

  protected readonly texte = new FormControl<string | OptionChoix>('', { nonNullable: true });
  protected readonly libelleDe = libelleOption;
  private readonly filtre = signal('');
  private readonly triees = computed(() => [...this.options()].sort((a, b) =>
    libelleOption(a).localeCompare(libelleOption(b), 'fr', { numeric: true, sensitivity: 'base' })));
  protected readonly filtrees = computed(() => filtrerParMots(this.triees(), this.filtre(), libelleOption));

  protected readonly etatErreur: ErrorStateMatcher = {
    isErrorState: () => this.controle().invalid && this.controle().touched,
  };
  /** Dernière valeur du contrôle montrée dans le champ. */
  private montree: string | null = null;

  constructor() {
    this.texte.valueChanges.pipe(takeUntilDestroyed()).subscribe(v => {
      if (typeof v === 'string') { this.filtre.set(v); return; }
      this.filtre.set('');
      this.choisir(v.id);
    });
    // Liste arrivée après la valeur : le nom peut enfin s'afficher.
    effect(() => { this.options(); untracked(() => this.retablir()); });
  }

  /** Valeur ou verrouillage posés par le formulaire, y compris sans événement (`emitEvent: false`). */
  ngDoCheck(): void {
    const c = this.controle();
    if (c.disabled !== this.texte.disabled) {
      if (c.disabled) this.texte.disable({ emitEvent: false });
      else this.texte.enable({ emitEvent: false });
    }
    if (c.value !== this.montree) this.retablir();
  }

  protected readonly afficher = (o: OptionChoix | string | null): string =>
    o == null ? '' : typeof o === 'string' ? o : libelleOption(o);

  /** Clic sur un choix déjà fait : son texte est sélectionné, taper lance aussitôt une autre recherche. */
  protected toutSelectionner(e: Event): void {
    if (typeof this.texte.value !== 'string') (e.target as HTMLInputElement).select();
  }

  /** Liste refermée : champ vidé, le choix est retiré ; sinon il est rétabli. */
  protected refermee(): void {
    const v = this.texte.value;
    if (typeof v !== 'string') return;
    if (!v.trim() && this.controle().value) this.choisir(null);
    this.retablir();
  }

  private choisir(id: string | null): void {
    this.montree = id;
    this.controle().setValue(id);
    this.controle().markAsDirty();
  }

  private retablir(): void {
    this.montree = this.controle().value;
    const o = this.options().find(x => x.id === this.montree) ?? '';
    if (this.texte.value !== o) this.texte.setValue(o, { emitEvent: false });
    this.filtre.set('');
  }
}
