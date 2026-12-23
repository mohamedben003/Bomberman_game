import { ChangeDetectionStrategy, Component, computed, effect, input, signal, OnDestroy } from '@angular/core';

import type { HudPlayer } from '../../core/game-view.service';

/** Lives, bombs, range and speed of every player; only changes when values do. */
@Component({
  selector: 'app-hud',
  template: `
    <section class="hud panel">
      <h2 class="hud__title">Players <span>{{ stats().length }}</span></h2>
      <ul class="hud__list">
        @for (player of stats(); track player.playerId) {
          <li class="hud__row" [class.hud__row--me]="player.playerId === youId()">
            <span [class]="'dot p' + player.slot"></span>
            <span class="hud__name">{{ player.nickname }}</span>
            @if (player.playerId === youId()) { <b class="hud__you">YOU</b> }
            <span class="hud__lives" [attr.aria-label]="player.lives + ' lives'">
              {{ player.alive ? '♥'.repeat(player.lives) : 'OUT' }}
            </span>
          </li>
        }
      </ul>

      @if (me(); as player) {
        <h2 class="hud__title">Power-ups</h2>
        <dl class="hud__stats">
          <div class="hud__stat" title="Bombs available to place / total capacity">
            <dt><i class="perk t5"></i>Bombs</dt>
            <dd>{{ player.maxBombs - player.activeBombs }}/{{ player.maxBombs }}</dd>
            <small>{{ player.maxBombs >= 5 ? 'MAX' : 'ready' }}</small>
          </div>
          <div class="hud__stat" title="Blast distance in each direction for new bombs">
            <dt><i class="perk t6"></i>Range</dt>
            <dd>{{ player.range }}</dd>
            <small>{{ player.range >= 6 ? 'MAX' : player.range === 1 ? 'tile' : 'tiles' }}</small>
          </div>
          <div class="hud__stat" title="Movement speed in tiles per second">
            <dt><i class="perk t7"></i>Speed</dt>
            <dd>{{ player.speed }}</dd>
            <small>{{ player.speedLevel >= 3 ? 'MAX' : 'tiles/s' }}</small>
          </div>
        </dl>
        @if (player.kick || player.shieldSeconds || player.remote) {
          <div class="hud__abilities">
            @if (player.kick) {
              <span title="Walk into a bomb to push it"><i class="perk t8"></i>Kick</span>
            }
            @if (player.shieldSeconds) {
              <span title="Protected from flames"><i class="perk t9"></i>{{ player.shieldSeconds }}s</span>
            }
            @if (player.remote) {
              <span title="Space at full capacity detonates your oldest bomb"><i class="perk t10"></i>Remote</span>
            }
          </div>
        }
        <div class="hud__notice" role="status">
          @if (notice()) {
            <strong>{{ notice() }}</strong>
          } @else {
            {{ player.remote && player.activeBombs >= player.maxBombs
              ? 'Space detonates your oldest bomb.'
              : 'Walk over a token to collect it.' }}
          }
        </div>
        @if (!player.alive) {
          <p class="hud__spectating" role="status">You are out - spectating.</p>
        }
      }
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HudComponent implements OnDestroy {
  readonly stats = input.required<readonly HudPlayer[]>();
  readonly youId = input<string | null>(null);

  protected readonly me = computed(() => {
    const id = this.youId();
    return id ? (this.stats().find((player) => player.playerId === id) ?? null) : null;
  });

  protected readonly notice = signal('');
  private previous?: HudPlayer;
  private timer?: ReturnType<typeof setTimeout>;

  constructor() {
    effect(() => {
      const current = this.me();
      const last = this.previous;
      this.previous = current ?? undefined;
      if (!last || !current || last.playerId !== current.playerId) {
        clearTimeout(this.timer);
        this.notice.set('');
        return;
      }

      // Only confirmed upgrades count. Placing or detonating a bomb changes
      // activeBombs too, but never grants extra capacity.
      const gains: string[] = [];
      if (current.maxBombs > last.maxBombs) gains.push('Bomb capacity +' + (current.maxBombs - last.maxBombs));
      if (current.range > last.range) gains.push('Blast range +' + (current.range - last.range));
      if (current.speed > last.speed) gains.push('Speed +' + (current.speed - last.speed).toFixed(1) + ' tiles/s');
      if (current.kick && !last.kick) gains.push('Kick · walk into bombs to push');
      if ((current.shieldSeconds ?? 0) > (last.shieldSeconds ?? 0)) gains.push('Shield · 5s');
      if (current.remote && !last.remote) gains.push('Remote · Space at full capacity');
      if (gains.length) {
        clearTimeout(this.timer);
        this.notice.set(gains.join(' · '));
        this.timer = setTimeout(() => this.notice.set(''), 2400);
      }
    });
  }

  ngOnDestroy(): void {
    clearTimeout(this.timer);
  }
}
