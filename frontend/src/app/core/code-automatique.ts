import { DestroyRef } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AbstractControl } from '@angular/forms';
import { Observable, Subject, merge, of } from 'rxjs';
import { catchError, debounceTime, filter, map, switchMap } from 'rxjs/operators';

/** Aide du champ Code à la création (maquette présentée à MMED le 14/12/2026). */
export const AIDE_CODE_AUTOMATIQUE = 'Généré à partir du nom — modifiable';

/**
 * Code rempli pendant la saisie du nom (évolution MMED du 14/12/2026) : le
 * serveur propose le code que donnerait la création, suffixe d'unicité compris
 * (« 2025 » déjà pris donne « 2025-2 »).
 *
 * Le champ reste modifiable : dès que la personne y saisit autre chose, il
 * n'est plus remplacé ; vidé, il redevient automatique. Un code proposé et non
 * modifié part vide : le serveur le recalcule à l'enregistrement, ce qui évite
 * un conflit si un autre code identique a été créé entre-temps. Sans réponse du
 * serveur (droits, réseau), le champ reste vide et le serveur génère le code.
 */
export class CodeAutomatique {
  private auto = true;
  private propose = '';
  private readonly relance = new Subject<void>();

  constructor(
    private readonly nom: AbstractControl,
    private readonly code: AbstractControl,
    proposer: (nom: string) => Observable<string>,
    destroyRef: DestroyRef,
    delaiMs = 300,
  ) {
    merge(nom.valueChanges, this.relance.pipe(map(() => nom.value))).pipe(
      map(v => String(v ?? '').trim()),
      debounceTime(delaiMs),
      filter(() => this.auto),
      switchMap(v => (v ? proposer(v).pipe(catchError(() => of(''))) : of(''))),
      takeUntilDestroyed(destroyRef),
    ).subscribe(c => {
      if (!this.auto) return;
      this.propose = c;
      this.code.setValue(c);
    });
  }

  /** À brancher sur la saisie dans le champ Code. */
  saisi(): void {
    const v = this.valeur();
    this.auto = v === '' || v === this.propose;
    if (v === '') this.relance.next();
  }

  /** Code à envoyer : vide tant que c'est la proposition (le serveur la recalcule), sinon le code saisi. */
  aEnvoyer(): string {
    return this.auto ? '' : this.valeur();
  }

  private valeur(): string {
    return String(this.code.value ?? '').trim();
  }
}
