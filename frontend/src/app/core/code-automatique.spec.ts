import { DestroyRef } from '@angular/core';
import { FormControl } from '@angular/forms';
import { Observable, of, throwError } from 'rxjs';
import { CodeAutomatique } from './code-automatique';

/** Évolution MMED du 14/12/2026 : code rempli pendant la saisie du nom, et modifiable. */
describe('CodeAutomatique', () => {
  const finDeVie: (() => void)[] = [];
  const destroyRef = {
    onDestroy: (f: () => void) => { finDeVie.push(f); return () => undefined; },
  } as unknown as DestroyRef;

  beforeEach(() => vi.useFakeTimers());
  afterEach(() => { finDeVie.splice(0).forEach(f => f()); vi.useRealTimers(); });

  function monter(proposer: (nom: string) => Observable<string>) {
    const nom = new FormControl('');
    const code = new FormControl('');
    return { nom, code, auto: new CodeAutomatique(nom, code, proposer, destroyRef) };
  }

  it('remplit le code avec la proposition du serveur une fois la saisie posée', () => {
    const demandes: string[] = [];
    const { nom, code, auto } = monter(n => { demandes.push(n); return of(n === '2025' ? '2025-2' : '?'); });
    nom.setValue('20');
    vi.advanceTimersByTime(100);
    nom.setValue('2025');
    vi.advanceTimersByTime(300);
    expect(demandes).toEqual(['2025']);
    expect(code.value).toBe('2025-2');
    expect(auto.aEnvoyer()).toBe(''); // proposition non modifiée : le serveur la recalcule à l'enregistrement
  });

  it('garde le code saisi à la main, même si le nom change ensuite', () => {
    const demandes: string[] = [];
    const { nom, code, auto } = monter(n => { demandes.push(n); return of('ORDRE-DE-SERVICE'); });
    nom.setValue('Ordre de service');
    vi.advanceTimersByTime(300);
    code.setValue('OS');
    auto.saisi();
    nom.setValue('Ordre de service n° 2');
    vi.advanceTimersByTime(300);
    expect(code.value).toBe('OS');
    expect(demandes).toEqual(['Ordre de service']);
    expect(auto.aEnvoyer()).toBe('OS');
  });

  it('vidé, le code redevient automatique', () => {
    const { nom, code, auto } = monter(n => of(n.toUpperCase()));
    nom.setValue('lot');
    vi.advanceTimersByTime(300);
    code.setValue('MANUEL');
    auto.saisi();
    code.setValue('');
    auto.saisi();
    vi.advanceTimersByTime(300);
    expect(code.value).toBe('LOT');
    expect(auto.aEnvoyer()).toBe('');
  });

  it('sans réponse du serveur, le champ reste vide et le code sera généré à l\'enregistrement', () => {
    const { nom, code, auto } = monter(() => throwError(() => new Error('403')));
    nom.setValue('Marché 20-2025');
    vi.advanceTimersByTime(300);
    expect(code.value).toBe('');
    expect(auto.aEnvoyer()).toBe('');
  });
});
