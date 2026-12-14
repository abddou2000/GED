import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatButtonModule } from '@angular/material/button';
import { map } from 'rxjs/operators';
import { AIDE_CODE_AUTOMATIQUE, CodeAutomatique } from '../../../core/code-automatique';
import { TypeDocumentService } from '../type-document.service';
import { FILE_TYPES, TypeDocument, TypeDocumentRequest, POINTS_DEPART } from '../type-document.model';
import { WorkspaceService } from '../../workspace/workspace.service';
import { SelectOption } from '../../workspace/workspace.model';
import { PlanIndexationService } from '../../plan-indexation/plan-indexation.service';

interface DialogData {
  type: TypeDocument | null;
}

/**
 * Formulaire créer / éditer un type de document : dossier facultatif (vide : le
 * type vaut pour tous les dossiers ; sinon ce dossier et ses sous-dossiers),
 * plan d'indexation facultatif, formats et taille max. À la création, le code se
 * remplit pendant la saisie du libellé et reste modifiable.
 */
@Component({
  selector: 'app-type-document-form',
  imports: [
    ReactiveFormsModule, MatDialogModule, MatFormFieldModule, MatInputModule,
    MatSelectModule, MatButtonModule,
  ],
  templateUrl: './type-document-form.html',
  styleUrl: './type-document-form.scss',
})
export class TypeDocumentForm implements OnInit {
  private fb = inject(FormBuilder);
  private service = inject(TypeDocumentService);
  private workspaceService = inject(WorkspaceService);
  private planService = inject(PlanIndexationService);
  private ref = inject(MatDialogRef<TypeDocumentForm>);
  private destroyRef = inject(DestroyRef);
  data = inject<DialogData>(MAT_DIALOG_DATA);

  readonly fileTypes = FILE_TYPES;
  workspaces = signal<SelectOption[]>([]);
  plans = signal<SelectOption[]>([]);
  loading = signal(false);
  serverError = signal<string | null>(null);
  /** Création : code rempli pendant la saisie du libellé (évolution du 14/12/2026). */
  codeAuto: CodeAutomatique | null = null;
  readonly aideCode = AIDE_CODE_AUTOMATIQUE;

  form: FormGroup = this.fb.group({
    // Facultatif (évolution du 14/12/2026) : vide, le serveur le tire du libellé.
    code: [''],
    typeDeDocument: ['', Validators.required],
    description: ['', Validators.required],
    // Facultatif : vide, le type vaut pour tous les dossiers ; renseigné, il fixe
    // le périmètre de rangement (le dossier et ses sous-dossiers).
    workspaceId: [null as string | null],
    planIndexationId: [null as string | null],
    typeAutorise: [[] as string[], Validators.required],
    tailleMaxMo: [10, [Validators.required, Validators.min(5)]],
    dureeConservationMois: [null as number | null, [Validators.min(1), Validators.max(1200)]],
    pointDepart: ['DATE_DOCUMENT'],
    pointDepartIndexCode: [null as string | null],
    confidentialiteDefaut: ['PUBLIC'],
  });

  readonly pointsDepart = POINTS_DEPART;

  get isEdit(): boolean { return !!this.data.type; }

  ngOnInit(): void {
    this.workspaceService.forSelect().subscribe(l => this.workspaces.set(l));
    this.planService.forSelect().subscribe(l => this.plans.set(l));
    if (!this.data.type) {
      this.codeAuto = new CodeAutomatique(this.form.get('typeDeDocument')!, this.form.get('code')!,
        nom => this.service.codePropose(nom).pipe(map(r => r.code)), this.destroyRef);
    }

    if (this.data.type) {
      const t = this.data.type;
      this.form.patchValue({
        code: t.code, typeDeDocument: t.typeDeDocument, description: t.description,
        workspaceId: t.workspace?.id ?? null, planIndexationId: t.planIndexation?.id ?? null,
        typeAutorise: t.typeAutorise, tailleMaxMo: t.tailleMaxMo,
        dureeConservationMois: t.dureeConservationMois ?? null, pointDepart: t.pointDepart ?? 'DATE_DOCUMENT',
        pointDepartIndexCode: t.pointDepartIndexCode ?? null, confidentialiteDefaut: t.confidentialiteDefaut ?? 'PUBLIC',
      });
    }
  }

  submit(): void {
    this.serverError.set(null);
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const v = this.form.value;
    const body: TypeDocumentRequest = {
      code: this.codeAuto ? this.codeAuto.aEnvoyer() : (v.code ?? '').trim(),
      typeDeDocument: v.typeDeDocument, description: v.description,
      workspaceId: v.workspaceId ?? null, planIndexationId: v.planIndexationId ?? null,
      typeAutorise: v.typeAutorise ?? [], tailleMaxMo: v.tailleMaxMo,
      // Renvoyés à chaque modification : les omettre effacerait la conservation du type.
      dureeConservationMois: v.dureeConservationMois || null, pointDepart: v.pointDepart ?? 'DATE_DOCUMENT',
      pointDepartIndexCode: v.pointDepart === 'METADONNEE' ? v.pointDepartIndexCode : null,
      confidentialiteDefaut: v.confidentialiteDefaut ?? null,
    };
    this.loading.set(true);
    const call = this.data.type
      ? this.service.update(this.data.type.id, body)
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
