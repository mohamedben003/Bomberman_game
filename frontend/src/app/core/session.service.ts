import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Observable, tap } from 'rxjs';

import type { GuestSession } from './models/session.models';

/**
 * Creates the guest session required by `JOIN` and keeps it in memory.
 *
 * The session is deliberately not persisted: refreshing the browser loses it and the player
 * returns to the nickname page (PROTOCOL.md §2.1, §7). The nickname itself is kept so
 * "play again" can pre-fill it.
 */
@Injectable({ providedIn: 'root' })
export class SessionService {
  private readonly http = inject(HttpClient);
  private readonly state = signal<GuestSession | null>(null);
  private readonly lastNicknameState = signal<string | null>(null);
  private readonly roomCodeState = signal<string | null>(null);
  private readonly soloState = signal(false);

  readonly session = this.state.asReadonly();
  readonly sessionId = computed(() => this.state()?.sessionId ?? null);
  readonly nickname = computed(() => this.state()?.nickname ?? null);
  readonly active = computed(() => this.state() !== null);
  /** Last nickname used in this tab, kept across `clear()` for the play-again form. */
  readonly lastNickname = this.lastNicknameState.asReadonly();
  /** Optional code typed on the nickname form; sent in `JOIN` to target one room. */
  readonly roomCode = this.roomCodeState.asReadonly();
  /** `true` when the next `JOIN` asks for a private room with one bot. */
  readonly solo = this.soloState.asReadonly();

  create(nickname: string): Observable<GuestSession> {
    const body = { nickname: nickname.trim() };
    return this.http
      .post<GuestSession>('/api/sessions', body)
      .pipe(
        tap((session) => {
          this.state.set(session);
          this.lastNicknameState.set(session.nickname);
        }),
      );
  }

  /** Remembers the optional room code for the next `JOIN`. */
  rememberRoomCode(code: string | null): void {
    const normalized = code?.trim().toUpperCase() ?? '';
    this.roomCodeState.set(normalized.length > 0 ? normalized : null);
  }

  /** Remembers whether the next `JOIN` is a solo match against the bot. */
  rememberSolo(solo: boolean): void {
    this.soloState.set(solo);
  }

  /** Ends the session but remembers the nickname for the next one. */
  clear(): void {
    this.state.set(null);
    this.roomCodeState.set(null);
    this.soloState.set(false);
  }

  /** Forgets the session and the remembered nickname. */
  reset(): void {
    this.state.set(null);
    this.lastNicknameState.set(null);
    this.roomCodeState.set(null);
    this.soloState.set(false);
  }
}
