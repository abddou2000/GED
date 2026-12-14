import { Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatButtonModule } from '@angular/material/button';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { MatChipsModule, MatChipInputEvent } from '@angular/material/chips';
import { MatIconModule } from '@angular/material/icon';
import { COMMA, ENTER } from '@angular/cdk/keycodes';
import { IndexService } from '../index.service';
import { FIELD_TYPES, IndexField, IndexRequest } from '../index.model';

/** Écritures d'un booléen admises par le serveur (ValeursMetadonnees), ramenées à « oui » / « non ». */
export function ouiNon(v: string | null): string {
  const s = (v ?? '').trim().toLowerCase();
  if (['true', 'vrai', 'oui', '1', 'o', 'yes'].includes(s)) return 'oui';
  if (['false', 'faux', 'non', '0', 'n', 'no'].includes(s)) return 'non';
  return '';
}

interface DialogData {
  index: IndexField | null;
}

/** Repères par index, au plus (règle du serveur). */
export const REPERES_MAX = 10;

/** Clé de comparaison d'un repère : sans majuscules ni accents. */
function cleRepere(r: string): string {
  return r.normalize('NFD').replace(/\p{M}+/gu, '').toLowerCase();
}

/** Formulaire créer / éditer un index — le champ « Valeurs » n'apparaît qu'en type Liste. */
@Component({
  selector: 'app-index-form',
  imports: [
    ReactiveFormsModule, MatDialogModule, MatFormFieldModule, MatInputModule,
    MatSelectModule, MatButtonModule, MatSlideToggleModule, MatChipsModule, MatIconModule,
  ],
  templateUrl: './index-form.html',
  styleUrl: './index-form.scss',
})
export class IndexForm implements OnInit {
  private fb = inject(FormBuilder);
  private service = inject(IndexService);
  private ref = inject(MatDialogRef<IndexForm>);
  data = inject<DialogData>(MAT_DIALOG_DATA);

  readonly fieldTypes = FIELD_TYPES;
  loading = signal(false);
  serverError = signal<string | null>(null);

  /** Options d'une liste, une puce par valeur (comme l'original). Un champ
   *  texte à virgules laissait passer les doublons et les espaces parasites. */
  readonly separateurs = [ENTER, COMMA] as const;
  valeursListe = signal<string[]>([]);
  /** Signalé au moment d'enregistrer : une liste sans option ne propose rien. */
  erreurValeurs = signal(false);

  /**
   * Repères (évolution MMED du 14/12/2026, demande 2) : les libellés qui
   * précèdent la valeur dans le document (« Marché n° », « N° de marché »…),
   * par ordre de priorité. Entrée seule les valide : une virgule peut faire
   * partie d'un libellé.
   */
  readonly separateursRepere = [ENTER] as const;
  readonly reperesMax = REPERES_MAX;
  reperes = signal<string[]>([]);

  form: FormGroup = this.fb.group({
    nomIndex: ['', Validators.required],
    code: ['', Validators.required],
    fieldType: ['TEXTE', Validators.required],
    valeurParDefaut: [''],
    obligatoire: [false],
    indexePourRecherche: [false],
    indexDeGroupage: [false],
  });

  get isEdit(): boolean { return !!this.data.index; }
  get isListe(): boolean { return this.form.get('fieldType')?.value === 'LISTE'; }
  /** Booléen : la valeur par défaut se choisit (Oui / Non), elle ne se tape pas. */
  get isBooleen(): boolean { return this.form.get('fieldType')?.value === 'BOOLEEN'; }

  ngOnInit(): void {
    if (this.data.index) {
      const x = this.data.index;
      this.form.patchValue({
        nomIndex: x.nomIndex, code: x.code, fieldType: x.fieldType,
        valeurParDefaut: x.fieldType === 'BOOLEEN' ? ouiNon(x.valeurParDefaut) : x.valeurParDefaut ?? '',
        obligatoire: x.obligatoire, indexePourRecherche: x.indexePourRecherche,
        indexDeGroupage: x.indexDeGroupage,
      });
      this.valeursListe.set((x.valeurs ?? '').split(',').map(v => v.trim()).filter(Boolean));
      this.reperes.set(x.reperes ?? []);
    }
  }

  ajouterRepere(e: MatChipInputEvent): void {
    const r = (e.value ?? '').replace(/\s+/g, ' ').trim();
    // Même règle que le serveur : « Marché n° » et « MARCHE N° » sont un seul repère.
    if (r && this.reperes().length < REPERES_MAX && !this.reperes().some(x => cleRepere(x) === cleRepere(r))) {
      this.reperes.update(l => [...l, r]);
    }
    e.chipInput.clear();
  }

  retirerRepere(r: string): void {
    this.reperes.update(l => l.filter(x => x !== r));
  }

  ajouterValeur(e: MatChipInputEvent): void {
    const v = (e.value ?? '').trim();
    // Doublon silencieux : deux options identiques dans une liste déroulante
    // n'ont aucun sens et l'utilisateur ne verrait pas laquelle il choisit.
    if (v && !this.valeursListe().includes(v)) {
      this.valeursListe.update(l => [...l, v]);
      this.erreurValeurs.set(false);
    }
    e.chipInput.clear();
  }

  retirerValeur(v: string): void {
    this.valeursListe.update(l => l.filter(x => x !== v));
  }

  submit(): void {
    this.serverError.set(null);
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.isListe && this.valeursListe().length === 0) {
      this.erreurValeurs.set(true);
      return;
    }
    const v = this.form.value;
    const body: IndexRequest = {
      code: v.code, nomIndex: v.nomIndex, fieldType: v.fieldType,
      valeurs: v.fieldType === 'LISTE' ? this.valeursListe().join(',') : null,
      // Booléen : une valeur saisie sous un autre type ne passe pas en douce.
      valeurParDefaut: (v.fieldType === 'BOOLEEN' ? ouiNon(v.valeurParDefaut) : v.valeurParDefaut?.trim()) || null,
      obligatoire: v.obligatoire, indexePourRecherche: v.indexePourRecherche,
      indexDeGroupage: v.indexDeGroupage,
      reperes: this.reperes(),
    };
    this.loading.set(true);
    const call = this.data.index
      ? this.service.update(this.data.index.id, body)
      : this.service.create(body);
    call.subscribe({
      next: () => { this.loading.set(false); this.ref.close(true); },
      error: err => {
        this.loading.set(false);
        this.serverError.set(err?.error?.message ?? 'Une erreur est survenue.');
      },
    });
  }

  cancel(): void {
    this.ref.close(false);
  }
}
