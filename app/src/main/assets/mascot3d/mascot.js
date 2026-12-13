import * as THREE from './three.module.min.js';

const params = new URLSearchParams(window.location.search);

// Pre-allocated glow THREE.Color instances so animate() / applyRigFrame() make zero per-frame allocations
const EMOTION_GLOW_COLORS = Object.create(null);
Object.keys(EMOTION_WEIGHTS).forEach((key) => {
  EMOTION_GLOW_COLORS[key] = new THREE.Color(EMOTION_WEIGHTS[key].glow);
});

function normalizeEmotionName(raw) {
  const key = String(raw || 'idle').toLowerCase().trim();
  if (key === 'scanning') return 'curious_scanning';
  if (key === 'happy' || key === 'celebrating') return 'joyful';
  return EMOTION_WEIGHTS[key] ? key : 'idle';
}

function clampIntensity(val) {
  if (!Number.isFinite(val)) return 1.0;
  return Math.max(0.25, Math.min(3.0, val));
}

function clampFill(val) {
  if (!Number.isFinite(val)) return 0.35;
  return Math.max(0.0, Math.min(1.0, val));
}

function clampLockoutSeconds(val) {
  if (!Number.isFinite(val)) return 0;
  return Math.max(0, Math.round(val));
}

// Deterministic fixed-seed Mulberry32 PRNG (mirrors Kotlin MascotDeterministicRng)
function createDeterministicRng(seed = 0x434C4157) {
  let state = (seed >>> 0) || 0x6D2B79F5;
  return {
    nextFloat() {
      state = (state + 0x6D2B79F5) | 0;
      let t = Math.imul(state ^ (state >>> 15), 1 | state);
      t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    },
    nextRange(min, max) {
      return min + (max - min) * this.nextFloat();
    }
  };
}

function clamp01(x) {
  return x < 0 ? 0 : (x > 1 ? 1 : x);
}

function easeInOutCubic(t) {
  const x = clamp01(t);
  return x < 0.5 ? 4 * x * x * x : 1 - Math.pow(-2 * x + 2, 3) * 0.5;
}

function easeInOutSine(t) {
  const x = clamp01(t);
  return -(Math.cos(Math.PI * x) - 1) * 0.5;
}

function easeOutBack(t) {
  const x = clamp01(t);
  const c1 = 1.70158;
  const c3 = c1 + 1;
  const xm1 = x - 1;
  return 1 + c3 * xm1 * xm1 * xm1 + c1 * xm1 * xm1;
}

// Generic reusable tween state (zero-allocation per frame)
function createScalarTween(initialVal, defaultDurationSec = 0.42) {
  return {
    start: initialVal,
    target: initialVal,
    current: initialVal,
    startTime: 0,
    duration: defaultDurationSec,
    active: false,
    retarget(nextVal, nowSec, durationSec = defaultDurationSec) {
      const safe = Number.isFinite(nextVal) ? nextVal : this.target;
      if (Math.abs(safe - this.target) < 1e-4) return;
      this.start = this.current;
      this.target = safe;
      this.startTime = nowSec;
      this.duration = Math.max(0.05, durationSec);
      this.active = true;
    },
    snap(val) {
      const safe = Number.isFinite(val) ? val : this.current;
      this.start = safe;
      this.target = safe;
      this.current = safe;
      this.active = false;
    },
    sample(nowSec) {
      if (!this.active) return this.current;
      const u = clamp01((nowSec - this.startTime) / this.duration);
      this.current = this.start + (this.target - this.start) * easeInOutCubic(u);
      if (u >= 1) {
        this.current = this.target;
        this.active = false;
      }
      return this.current;
    }
  };
}

function createRestCycleController(seed = 0x434C4157) {
  const rng = createDeterministicRng(seed);
  const state = {
    phase: 'ACTIVE',
    phaseStartedSec: 0,
    phaseDurationSec: rng.nextRange(3.0, 6.0),
    lookTarget: rng.nextRange(-0.10, 0.10),
    breathAmp: 1.0,
    swayAmp: 1.0,
    lookOffset: 0,
    update(nowSec) {
      let elapsed = Math.max(0, nowSec - this.phaseStartedSec);
      while (elapsed >= this.phaseDurationSec) {
        this.phaseStartedSec += this.phaseDurationSec;
        elapsed = Math.max(0, nowSec - this.phaseStartedSec);
        if (this.phase === 'ACTIVE') {
          this.phase = 'REST';
          this.phaseDurationSec = rng.nextRange(2.0, 4.0);
        } else {
          this.phase = 'ACTIVE';
          this.lookTarget = rng.nextRange(-0.10, 0.10);
          this.phaseDurationSec = rng.nextRange(3.0, 6.0);
        }
      }
      const p = clamp01(elapsed / Math.max(0.001, this.phaseDurationSec));
      const edge = p < 0.15
        ? easeInOutSine(p / 0.15)
        : (p > 0.85 ? easeInOutSine((1 - p) / 0.15) : 1.0);
      if (this.phase === 'ACTIVE') {
        this.breathAmp = 0.30 + 0.70 * edge;
        this.swayAmp = edge;
        this.lookOffset = this.lookTarget * Math.sin(p * Math.PI);
      } else {
        this.breathAmp = 0.30;
        this.swayAmp = 0.0;
        this.lookOffset = 0.0;
      }
    }
  };
  return state;
}

function updateZzzBubbles(bubbles, timeSec, lockoutSec, isStatic) {
  const cadence = lockoutSec <= 0
    ? 1.0
    : (lockoutSec > 20 ? 0.78 : (lockoutSec > 8 ? 0.95 : 1.18));
  const baseCycle = 2.4;
  const cycleSec = baseCycle / cadence;
  const stagger = 0.6;
  for (let i = 0; i < bubbles.length; i++) {
    const b = bubbles[i];
    const progress = isStatic
      ? ((i * 0.28 + 0.18) % 1.0)
      : (Math.max(0, (timeSec + i * stagger) % cycleSec) / cycleSec);
    const travelSec = progress * baseCycle;
    const offsetY = travelSec * 0.25;
    const offsetX = progress * 0.18 + Math.sin(progress * Math.PI * 2 + i) * 0.045;
    const scale = 0.4 + 0.5 * progress;
    const fadeIn = clamp01(progress / 0.15);
    const opacity = fadeIn * clamp01(1.0 - progress);
    b.mesh.position.set(b.baseX + offsetX, b.baseY + offsetY, b.baseZ);
    b.mesh.scale.setScalar(scale);
    b.mat.opacity = opacity;
    b.mesh.visible = opacity > 0.01;
  }
}

let currentSceneName = (params.get('scene') || 'clawy').toLowerCase();
let currentEmotion = normalizeEmotionName(params.get('emotion') || 'idle');
let currentIntensity = clampIntensity(parseFloat(params.get('intensity') || '1'));
let currentFillLevel = clampFill(parseFloat(params.get('fill') || '0.35'));
let currentLockoutSeconds = clampLockoutSeconds(parseInt(params.get('lockout') || '0', 10));
let isDarkTheme = params.get('dark') === '1';
const allowAntialias = params.get('aa') !== '0';
const isStaticMode = params.get('static') === '1';

const canvas = document.getElementById('mascot-canvas');
let renderer = null;
let scene = null;
let camera = null;
let rootGroup = null;
let activeRig = null;
let isDisposed = false;
let isPaused = false;
let rafId = 0;
let startEpochMs = 0;
let lastFrameMs = 0;
let simTimeSec = 0;
let tapPulseTime = 0;
let tapBoost = 0;
let shakeTime = 0;
let unlockBoostTime = 0;
let joyfulFlyTime = 0;
let pointerX = 0;
let pointerY = 0;
let smoothPointerX = 0;
let smoothPointerY = 0;
let pointerDownPos = null;
let nextBlinkAt = 2.6;
let blinkProgress = 0;

const restCycle = createRestCycleController(0x434C4157);
const blinkRng = createDeterministicRng(0x424C4E4B);
const fillTween = createScalarTween(currentFillLevel, 1.0);
const sceneFadeTween = createScalarTween(1.0, 0.36);

const initialWeight = EMOTION_WEIGHTS[currentEmotion] || EMOTION_WEIGHTS.idle;
const emotionTweens = {
  bobAmp: createScalarTween(initialWeight.bobAmp, 0.42),
  bobFreq: createScalarTween(initialWeight.bobFreq, 0.42),
  tilt: createScalarTween(initialWeight.tilt, 0.42),
  leanX: createScalarTween(initialWeight.leanX, 0.42),
  raise: createScalarTween(initialWeight.raise, 0.42),
  spin: createScalarTween(initialWeight.spin, 0.42),
  pulse: createScalarTween(initialWeight.pulse, 0.42),
  squint: createScalarTween(initialWeight.squint, 0.36),
  browAngle: createScalarTween(initialWeight.browAngle, 0.36),
  mouthOpen: createScalarTween(initialWeight.mouthOpen, 0.36),
  mouthSmile: createScalarTween(initialWeight.mouthSmile, 0.36),
  antennaWiggle: createScalarTween(initialWeight.antennaWiggle, 0.42),
  clawJitter: createScalarTween(initialWeight.clawJitter, 0.36),
  doorOpen: createScalarTween(initialWeight.doorOpen, 0.48),
  sleepyBlend: createScalarTween(currentEmotion === 'sleepy' ? 1.0 : 0.0, 0.48),
  errorBlend: createScalarTween(currentEmotion === 'error_shake' ? 1.0 : 0.0, 0.32),
  unlockedBlend: createScalarTween(currentEmotion === 'unlocked' ? 1.0 : 0.0, 0.36),
  scanningBlend: createScalarTween(currentEmotion === 'curious_scanning' ? 1.0 : 0.0, 0.42),
  colorT: createScalarTween(1.0, 0.45)
};

let prevGlowColor = (EMOTION_GLOW_COLORS[currentEmotion] || EMOTION_GLOW_COLORS.idle).clone();
let targetGlowColor = (EMOTION_GLOW_COLORS[currentEmotion] || EMOTION_GLOW_COLORS.idle).clone();

let blended = {
  bobAmp: initialWeight.bobAmp,
  bobFreq: initialWeight.bobFreq,
  tilt: initialWeight.tilt,
  leanX: initialWeight.leanX,
  raise: initialWeight.raise,
  spin: initialWeight.spin,
  pulse: initialWeight.pulse,
  squint: initialWeight.squint,
  browAngle: initialWeight.browAngle,
  mouthOpen: initialWeight.mouthOpen,
  mouthSmile: initialWeight.mouthSmile,
  antennaWiggle: initialWeight.antennaWiggle,
  clawJitter: initialWeight.clawJitter,
  doorOpen: initialWeight.doorOpen,
  fill: currentFillLevel,
  sleepy: currentEmotion === 'sleepy' ? 1.0 : 0.0,
  error: currentEmotion === 'error_shake' ? 1.0 : 0.0,
  unlocked: currentEmotion === 'unlocked' ? 1.0 : 0.0,
  scanning: currentEmotion === 'curious_scanning' ? 1.0 : 0.0,
  color: (EMOTION_GLOW_COLORS[currentEmotion] || EMOTION_GLOW_COLORS.idle).clone()
};

function retargetEmotionTweens(emotionName, nowSec) {
  const target = EMOTION_WEIGHTS[emotionName] || EMOTION_WEIGHTS.idle;
  emotionTweens.bobAmp.retarget(target.bobAmp, nowSec, 0.44);
  emotionTweens.bobFreq.retarget(target.bobFreq, nowSec, 0.44);
  emotionTweens.tilt.retarget(target.tilt, nowSec, 0.42);
  emotionTweens.leanX.retarget(target.leanX, nowSec, 0.45);
  emotionTweens.raise.retarget(target.raise, nowSec, 0.46);
  emotionTweens.spin.retarget(target.spin, nowSec, 0.46);
  emotionTweens.pulse.retarget(target.pulse, nowSec, 0.44);
  emotionTweens.squint.retarget(target.squint, nowSec, 0.36);
  emotionTweens.browAngle.retarget(target.browAngle, nowSec, 0.36);
  emotionTweens.mouthOpen.retarget(target.mouthOpen, nowSec, 0.36);
  emotionTweens.mouthSmile.retarget(target.mouthSmile, nowSec, 0.36);
  emotionTweens.antennaWiggle.retarget(target.antennaWiggle, nowSec, 0.42);
  emotionTweens.clawJitter.retarget(target.clawJitter, nowSec, 0.34);
  emotionTweens.doorOpen.retarget(target.doorOpen, nowSec, 0.50);
  emotionTweens.sleepyBlend.retarget(emotionName === 'sleepy' ? 1.0 : 0.0, nowSec, 0.50);
  emotionTweens.errorBlend.retarget(emotionName === 'error_shake' ? 1.0 : 0.0, nowSec, 0.32);
  emotionTweens.unlockedBlend.retarget(emotionName === 'unlocked' ? 1.0 : 0.0, nowSec, 0.34);
  emotionTweens.scanningBlend.retarget(emotionName === 'curious_scanning' ? 1.0 : 0.0, nowSec, 0.42);
  prevGlowColor.copy(blended.color);
  targetGlowColor.copy(EMOTION_GLOW_COLORS[emotionName] || EMOTION_GLOW_COLORS.idle);
  emotionTweens.colorT.snap(0.0);
  emotionTweens.colorT.retarget(1.0, nowSec, 0.45);
}

function notifyError(err) {
  try {
    if (window.AndroidMascotCallback && typeof window.AndroidMascotCallback.onError === 'function') {
      window.AndroidMascotCallback.onError(String(err || 'WebGL init error'));
    }
  } catch (_) {}
}

function notifyReady(triCount) {
  try {
    if (window.AndroidMascotCallback && typeof window.AndroidMascotCallback.onReady === 'function') {
      window.AndroidMascotCallback.onReady(triCount);
    }
  } catch (_) {}
}

function notifyTap() {
  try {
    if (window.AndroidMascotCallback && typeof window.AndroidMascotCallback.onTap === 'function') {
      window.AndroidMascotCallback.onTap();
    }
  } catch (_) {}
}

function disposeObject3D(obj) {
  if (!obj) return;
  obj.traverse((child) => {
    if (child.geometry) {
      child.geometry.dispose();
    }
    if (child.material) {
      if (Array.isArray(child.material)) {
        child.material.forEach((m) => m && m.dispose());
      } else {
        child.material.dispose();
      }
    }
  });
}

function countTriangles(obj) {
  let tris = 0;
  if (!obj) return 0;
  obj.traverse((child) => {
    if (child.isMesh && child.geometry) {
      const geo = child.geometry;
      if (geo.index) {
        tris += geo.index.count / 3;
      } else if (geo.attributes && geo.attributes.position) {
        tris += geo.attributes.position.count / 3;
      }
    }
  });
  return Math.round(tris);
}

function createHeartMesh(material) {
  const s = new THREE.Shape();
  s.moveTo(0, -0.08);
  s.bezierCurveTo(0.08, -0.02, 0.11, 0.05, 0.05, 0.08);
  s.bezierCurveTo(0.02, 0.09, 0.0, 0.06, 0.0, 0.04);
  s.bezierCurveTo(0.0, 0.06, -0.02, 0.09, -0.05, 0.08);
  s.bezierCurveTo(-0.11, 0.05, -0.08, -0.02, 0, -0.08);
  const geo = new THREE.ExtrudeGeometry(s, {
    depth: 0.03,
    bevelEnabled: false,
    curveSegments: 8
  });
  geo.center();
  return new THREE.Mesh(geo, material);
}

/**
 * Scene: 'smiley' — ONE rounded emoji head ONLY (#FFD966), dark slate eyes (#1F2937),
 * curved mouth + happy ^^ eyes + frown + sleepy eyelids + Zzz bubbles.
 * No claws, shield, door, visor, or floating nodes.
 */
function buildSmileyRig() {
  const group = new THREE.Group();

  const headMat = new THREE.MeshStandardMaterial({
    color: 0xFFD966,
    roughness: 0.36,
    metalness: 0.05
  });
  const inkMat = new THREE.MeshStandardMaterial({
    color: 0x1F2937,
    roughness: 0.25,
    metalness: 0.08
  });
  const eyeHighlightMat = new THREE.MeshStandardMaterial({
    color: 0xFFFFFF,
    roughness: 0.20,
    metalness: 0.02
  });
  const cheekMat = new THREE.MeshStandardMaterial({
    color: 0xFDA4AF,
    roughness: 0.65,
    metalness: 0.0,
    transparent: true,
    opacity: 0.55
  });
  const zzzBaseMat = {
    color: 0x94A3B8,
    emissive: 0x64748B,
    emissiveIntensity: 0.25,
    roughness: 0.35,
    metalness: 0.05,
    transparent: true,
    opacity: 0.0
  };
  const zzzMats = [
    new THREE.MeshStandardMaterial(zzzBaseMat),
    new THREE.MeshStandardMaterial(zzzBaseMat),
    new THREE.MeshStandardMaterial(zzzBaseMat)
  ];

  // Single rounded sphere head
  const head = new THREE.Mesh(new THREE.SphereGeometry(0.76, 28, 22), headMat);
  head.scale.set(1.0, 0.98, 0.92);
  group.add(head);

  // Subtle cheek shading
  const cheekGeo = new THREE.SphereGeometry(0.13, 12, 10);
  const cheekL = new THREE.Mesh(cheekGeo, cheekMat);
  cheekL.position.set(-0.40, -0.08, 0.56);
  cheekL.scale.set(1.2, 0.65, 0.45);
  const cheekR = new THREE.Mesh(cheekGeo, cheekMat);
  cheekR.position.set(0.40, -0.08, 0.56);
  cheekR.scale.set(1.2, 0.65, 0.45);
  group.add(cheekL, cheekR);

  // Standard attentive eyes (with tracking pupils)
  const openEyesGroup = new THREE.Group();
  const eyeL = new THREE.Group();
  eyeL.position.set(-0.24, 0.14, 0.64);
  const orbL = new THREE.Mesh(new THREE.SphereGeometry(0.092, 14, 10), inkMat);
  const glintL = new THREE.Mesh(new THREE.SphereGeometry(0.028, 8, 8), eyeHighlightMat);
  glintL.position.set(-0.028, 0.030, 0.075);
  eyeL.add(orbL, glintL);

  const eyeR = new THREE.Group();
  eyeR.position.set(0.24, 0.14, 0.64);
  const orbR = new THREE.Mesh(new THREE.SphereGeometry(0.092, 14, 10), inkMat);
  const glintR = new THREE.Mesh(new THREE.SphereGeometry(0.028, 8, 8), eyeHighlightMat);
  glintR.position.set(-0.028, 0.030, 0.075);
  eyeR.add(orbR, glintR);
  openEyesGroup.add(eyeL, eyeR);
  group.add(openEyesGroup);

  // Happy closed ^^ curved eyes (for 'unlocked')
  const happyEyesGroup = new THREE.Group();
  const happyEyeGeo = new THREE.TorusGeometry(0.10, 0.028, 8, 16, Math.PI);
  const happyL = new THREE.Mesh(happyEyeGeo, inkMat);
  happyL.position.set(-0.24, 0.10, 0.66);
  const happyR = new THREE.Mesh(happyEyeGeo, inkMat);
  happyR.position.set(0.24, 0.10, 0.66);
  happyEyesGroup.add(happyL, happyR);
  happyEyesGroup.visible = false;
  group.add(happyEyesGroup);

  // Sleepy downward closed eyelids (for 'sleepy')
  const sleepyEyesGroup = new THREE.Group();
  const sleepyEyeGeo = new THREE.TorusGeometry(0.095, 0.026, 8, 16, Math.PI);
  const sleepyL = new THREE.Mesh(sleepyEyeGeo, inkMat);
  sleepyL.position.set(-0.24, 0.16, 0.66);
  sleepyL.rotation.z = Math.PI;
  const sleepyR = new THREE.Mesh(sleepyEyeGeo, inkMat);
  sleepyR.position.set(0.24, 0.16, 0.66);
  sleepyR.rotation.z = Math.PI;
  sleepyEyesGroup.add(sleepyL, sleepyR);
  sleepyEyesGroup.visible = false;
  group.add(sleepyEyesGroup);

  // Subtle brows for disapprove / attentive feel
  const browGeo = new THREE.CapsuleGeometry(0.022, 0.14, 4, 8);
  const browL = new THREE.Mesh(browGeo, inkMat);
  browL.position.set(-0.24, 0.31, 0.63);
  browL.rotation.z = Math.PI / 2;
  const browR = new THREE.Mesh(browGeo, inkMat);
  browR.position.set(0.24, 0.31, 0.63);
  browR.rotation.z = Math.PI / 2;
  browL.visible = false;
  browR.visible = false;
  group.add(browL, browR);

  // Curved smile / frown arcs
  const smileArc = new THREE.Mesh(
    new THREE.TorusGeometry(0.20, 0.030, 8, 20, Math.PI * 0.85),
    inkMat
  );
  smileArc.position.set(0, -0.09, 0.67);
  smileArc.rotation.z = Math.PI + Math.PI * 0.075;
  group.add(smileArc);

  const frownArc = new THREE.Mesh(
    new THREE.TorusGeometry(0.18, 0.030, 8, 20, Math.PI * 0.82),
    inkMat
  );
  frownArc.position.set(0, -0.28, 0.66);
  frownArc.rotation.z = Math.PI * 0.09;
  frownArc.visible = false;
  group.add(frownArc);

  const sleepyMouth = new THREE.Mesh(
    new THREE.SphereGeometry(0.068, 12, 10),
    inkMat
  );
  sleepyMouth.scale.set(1.15, 0.45, 0.55);
  sleepyMouth.position.set(0, -0.20, 0.67);
  sleepyMouth.visible = false;
  group.add(sleepyMouth);

  // Slow floating Zzz bubbles for lockout sleepy state (each bubble has independent opacity material)
  const zzzGroup = new THREE.Group();
  const z1 = new THREE.Mesh(new THREE.SphereGeometry(0.062, 10, 8), zzzMats[0]);
  z1.position.set(0.50, 0.38, 0.25);
  const z2 = new THREE.Mesh(new THREE.SphereGeometry(0.072, 10, 8), zzzMats[1]);
  z2.position.set(0.56, 0.44, 0.22);
  const z3 = new THREE.Mesh(new THREE.SphereGeometry(0.082, 10, 8), zzzMats[2]);
  z3.position.set(0.62, 0.50, 0.18);
  zzzGroup.add(z1, z2, z3);
  zzzGroup.visible = false;
  group.add(zzzGroup);

  const zzzBubbles = [
    { mesh: z1, mat: zzzMats[0], baseX: 0.50, baseY: 0.38, baseZ: 0.25 },
    { mesh: z2, mat: zzzMats[1], baseX: 0.56, baseY: 0.44, baseZ: 0.22 },
    { mesh: z3, mat: zzzMats[2], baseX: 0.62, baseY: 0.50, baseZ: 0.18 }
  ];

  return {
    type: 'smiley',
    group,
    headMat,
    openEyesGroup,
    eyeL,
    eyeR,
    happyEyesGroup,
    sleepyEyesGroup,
    browL,
    browR,
    smileArc,
    frownArc,
    sleepyMouth,
    zzzGroup,
    zzzBubbles
  };
}

/**
 * Scene: 'bin' — Clean-screen recycle bin with Cobalt Blue + Gunmetal body,
 * hinged lid, recycle emblem, crumpled paper meshes driven by fill (0.0–1.0),
 * and joyful/proud/scanning/worried/sleepy animations.
 */
function buildBinRig() {
  const group = new THREE.Group();

  const bodyMat = new THREE.MeshStandardMaterial({
    color: 0x2563EB,
    roughness: 0.34,
    metalness: 0.18
  });
  const bodyAccentMat = new THREE.MeshStandardMaterial({
    color: 0x60A5FA,
    roughness: 0.30,
    metalness: 0.22
  });
  const gunmetalMat = new THREE.MeshStandardMaterial({
    color: 0x1E293B,
    roughness: 0.38,
    metalness: 0.42
  });
  const innerDarkMat = new THREE.MeshStandardMaterial({
    color: 0x0F172A,
    roughness: 0.75,
    metalness: 0.08
  });
  const recycleMat = new THREE.MeshStandardMaterial({
    color: 0x4ADE80,
    emissive: 0x2E7D5B,
    emissiveIntensity: 0.32,
    roughness: 0.28,
    metalness: 0.10
  });
  const paperLightMat = new THREE.MeshStandardMaterial({
    color: 0xF8FAFC,
    roughness: 0.80,
    metalness: 0.02
  });
  const paperBlueMat = new THREE.MeshStandardMaterial({
    color: 0xDBEAFE,
    roughness: 0.78,
    metalness: 0.02
  });
  const sparkleMat = new THREE.MeshStandardMaterial({
    color: 0x4ADE80,
    emissive: 0x2E7D5B,
    emissiveIntensity: 0.48,
    roughness: 0.22,
    metalness: 0.12
  });
  const zzzBaseMat = {
    color: 0x94A3B8,
    emissive: 0x64748B,
    emissiveIntensity: 0.25,
    roughness: 0.35,
    metalness: 0.05,
    transparent: true,
    opacity: 0.0
  };
  const zzzMats = [
    new THREE.MeshStandardMaterial(zzzBaseMat),
    new THREE.MeshStandardMaterial(zzzBaseMat),
    new THREE.MeshStandardMaterial(zzzBaseMat)
  ];

  // Tapered cylindrical canister (outer shell + dark inner recess)
  const canister = new THREE.Mesh(
    new THREE.CylinderGeometry(0.56, 0.44, 0.96, 26),
    bodyMat
  );
  canister.position.set(0, -0.14, 0);
  group.add(canister);

  const innerWell = new THREE.Mesh(
    new THREE.CylinderGeometry(0.50, 0.42, 0.14, 22),
    innerDarkMat
  );
  innerWell.position.set(0, 0.28, 0);
  group.add(innerWell);

  // Horizontal decorative ribs
  const baseFoot = new THREE.Mesh(
    new THREE.CylinderGeometry(0.455, 0.445, 0.08, 24),
    gunmetalMat
  );
  baseFoot.position.set(0, -0.60, 0);
  group.add(baseFoot);

  const rimCollar = new THREE.Mesh(
    new THREE.TorusGeometry(0.555, 0.048, 10, 28),
    gunmetalMat
  );
  rimCollar.rotation.x = Math.PI / 2;
  rimCollar.position.set(0, 0.34, 0);
  group.add(rimCollar);

  // Subtle recycle emblem on front face
  const emblemGroup = new THREE.Group();
  emblemGroup.position.set(0, -0.14, 0.51);
  const arrowRing = new THREE.Mesh(
    new THREE.TorusGeometry(0.16, 0.024, 8, 22),
    recycleMat
  );
  emblemGroup.add(arrowRing);
  for (let i = 0; i < 3; i++) {
    const angle = (i * Math.PI * 2) / 3;
    const tip = new THREE.Mesh(new THREE.ConeGeometry(0.042, 0.075, 6), recycleMat);
    tip.position.set(Math.cos(angle) * 0.16, Math.sin(angle) * 0.16, 0.01);
    tip.rotation.z = angle;
    emblemGroup.add(tip);
  }
  group.add(emblemGroup);

  // Hinged lid at back rim (tilts/opens smoothly)
  const lidPivot = new THREE.Group();
  lidPivot.position.set(0, 0.39, -0.52);

  const lidDisk = new THREE.Mesh(
    new THREE.CylinderGeometry(0.57, 0.59, 0.09, 26),
    gunmetalMat
  );
  lidDisk.position.set(0, 0.04, 0.52);
  const lidTrim = new THREE.Mesh(
    new THREE.TorusGeometry(0.57, 0.022, 8, 26),
    bodyAccentMat
  );
  lidTrim.rotation.x = Math.PI / 2;
  lidTrim.position.set(0, 0.04, 0.52);
  const lidHandle = new THREE.Mesh(
    new THREE.BoxGeometry(0.26, 0.06, 0.08),
    bodyAccentMat
  );
  lidHandle.position.set(0, 0.11, 0.52);
  lidPivot.add(lidDisk, lidTrim, lidHandle);
  group.add(lidPivot);

  // 12 crumpled paper balls inside / rising to overflow
  const paperSpecs = [
    [-0.18, 0.24, 0.12],
    [0.18, 0.23, -0.10],
    [0.00, 0.25, 0.20],
    [-0.22, 0.34, -0.14],
    [0.20, 0.35, 0.14],
    [0.00, 0.36, -0.02],
    [-0.16, 0.44, 0.14],
    [0.18, 0.45, -0.12],
    [0.02, 0.47, 0.04],
    [-0.14, 0.57, -0.08],
    [0.15, 0.58, 0.11],
    [-0.01, 0.64, 0.00]
  ];
  const papers = [];
  const paperGeo = new THREE.IcosahedronGeometry(0.115, 0);
  for (let i = 0; i < paperSpecs.length; i++) {
    const [px, py, pz] = paperSpecs[i];
    const mesh = new THREE.Mesh(paperGeo, i % 2 === 0 ? paperLightMat : paperBlueMat);
    mesh.position.set(px, py, pz);
    mesh.rotation.set(i * 0.9, i * 1.3, i * 0.5);
    group.add(mesh);
    papers.push({
      mesh,
      basePos: new THREE.Vector3(px, py, pz),
      threshold: (i + 1) / (paperSpecs.length + 1),
      index: i
    });
  }

  // Sparkle gems for empty / proud / joyful celebration
  const sparkles = [];
  const sparkleGeo = new THREE.OctahedronGeometry(0.068, 0);
  const sparkleCoords = [
    [-0.64, 0.58, 0.15],
    [0.64, 0.54, 0.12],
    [-0.36, 0.86, 0.08],
    [0.38, 0.84, -0.08]
  ];
  for (let i = 0; i < sparkleCoords.length; i++) {
    const [sx, sy, sz] = sparkleCoords[i];
    const s = new THREE.Mesh(sparkleGeo, sparkleMat);
    s.position.set(sx, sy, sz);
    s.visible = false;
    group.add(s);
    sparkles.push({ mesh: s, basePos: new THREE.Vector3(sx, sy, sz), index: i });
  }

  // Zzz bubbles when sleepy (independent opacity + scale per bubble)
  const zzzGroup = new THREE.Group();
  const z1 = new THREE.Mesh(new THREE.SphereGeometry(0.058, 10, 8), zzzMats[0]);
  z1.position.set(0.44, 0.50, 0.25);
  const z2 = new THREE.Mesh(new THREE.SphereGeometry(0.068, 10, 8), zzzMats[1]);
  z2.position.set(0.50, 0.56, 0.22);
  const z3 = new THREE.Mesh(new THREE.SphereGeometry(0.078, 10, 8), zzzMats[2]);
  z3.position.set(0.56, 0.62, 0.18);
  zzzGroup.add(z1, z2, z3);
  zzzGroup.visible = false;
  group.add(zzzGroup);

  const zzzBubbles = [
    { mesh: z1, mat: zzzMats[0], baseX: 0.44, baseY: 0.50, baseZ: 0.25 },
    { mesh: z2, mat: zzzMats[1], baseX: 0.50, baseY: 0.56, baseZ: 0.22 },
    { mesh: z3, mat: zzzMats[2], baseX: 0.56, baseY: 0.62, baseZ: 0.18 }
  ];

  return {
    type: 'bin',
    group,
    bodyMat,
    bodyAccentMat,
    gunmetalMat,
    recycleMat,
    sparkleMat,
    lidPivot,
    papers,
    sparkles,
    zzzGroup,
    zzzBubbles
  };
}

function buildClawyRig() {
  const group = new THREE.Group();
  const shellMat = new THREE.MeshStandardMaterial({ color: 0xD32F2F, roughness: 0.34, metalness: 0.08 });
  const shellDeepMat = new THREE.MeshStandardMaterial({ color: 0xB71C1C, roughness: 0.36, metalness: 0.10 });
  const bellyMat = new THREE.MeshStandardMaterial({ color: 0xF1F5F9, roughness: 0.48, metalness: 0.03 });
  const darkEyeMat = new THREE.MeshStandardMaterial({ color: 0x0F172A, roughness: 0.20, metalness: 0.10 });
  const eyeWhiteMat = new THREE.MeshStandardMaterial({ color: 0xFFFFFF, roughness: 0.24, metalness: 0.02 });
  const accentMat = new THREE.MeshStandardMaterial({ color: 0x2563EB, emissive: 0x2563EB, emissiveIntensity: 0.35, roughness: 0.28, metalness: 0.15 });
  const sweatMat = new THREE.MeshStandardMaterial({ color: 0x38BDF8, emissive: 0x0284C7, emissiveIntensity: 0.35, roughness: 0.15, metalness: 0.1 });
  const heartMat = new THREE.MeshStandardMaterial({ color: 0xE11D48, emissive: 0xBE123C, emissiveIntensity: 0.45, roughness: 0.25, metalness: 0.1 });
  const zzzBaseMat = {
    color: 0x94A3B8,
    emissive: 0x64748B,
    emissiveIntensity: 0.3,
    roughness: 0.35,
    metalness: 0.05,
    transparent: true,
    opacity: 0.0
  };
  const zzzMats = [
    new THREE.MeshStandardMaterial(zzzBaseMat),
    new THREE.MeshStandardMaterial(zzzBaseMat),
    new THREE.MeshStandardMaterial(zzzBaseMat)
  ];

  const body = new THREE.Mesh(new THREE.SphereGeometry(0.60, 20, 14), shellMat);
  body.scale.set(1.04, 1.12, 0.92);
  group.add(body);

  const belly = new THREE.Mesh(new THREE.SphereGeometry(0.45, 16, 12), bellyMat);
  belly.position.set(0, -0.09, 0.24);
  belly.scale.set(0.88, 0.92, 0.72);
  group.add(belly);

  const tailGroup = new THREE.Group();
  tailGroup.position.set(0, -0.64, -0.14);
  const seg1 = new THREE.Mesh(new THREE.CylinderGeometry(0.31, 0.23, 0.24, 14), shellMat);
  tailGroup.add(seg1);
  const finL = new THREE.Mesh(new THREE.BoxGeometry(0.32, 0.08, 0.24), shellDeepMat);
  finL.position.set(-0.20, -0.14, -0.02);
  finL.rotation.z = 0.25;
  tailGroup.add(finL);
  const finR = new THREE.Mesh(new THREE.BoxGeometry(0.32, 0.08, 0.24), shellDeepMat);
  finR.position.set(0.20, -0.14, -0.02);
  finR.rotation.z = -0.25;
  tailGroup.add(finR);
  group.add(tailGroup);

  const eyeL = new THREE.Group();
  eyeL.position.set(-0.22, 0.28, 0.50);
  const scleraL = new THREE.Mesh(new THREE.SphereGeometry(0.14, 14, 10), eyeWhiteMat);
  const pupilL = new THREE.Mesh(new THREE.SphereGeometry(0.072, 10, 8), darkEyeMat);
  pupilL.position.set(0, 0, 0.096);
  const heartL = createHeartMesh(heartMat);
  heartL.position.set(0, 0, 0.14);
  heartL.visible = false;
  eyeL.add(scleraL, pupilL, heartL);

  const eyeR = new THREE.Group();
  eyeR.position.set(0.22, 0.28, 0.50);
  const scleraR = new THREE.Mesh(new THREE.SphereGeometry(0.14, 14, 10), eyeWhiteMat);
  const pupilR = new THREE.Mesh(new THREE.SphereGeometry(0.072, 10, 8), darkEyeMat);
  pupilR.position.set(0, 0, 0.096);
  const heartR = createHeartMesh(heartMat);
  heartR.position.set(0, 0, 0.14);
  heartR.visible = false;
  eyeR.add(scleraR, pupilR, heartR);

  const browGeo = new THREE.BoxGeometry(0.22, 0.045, 0.05);
  const browL = new THREE.Mesh(browGeo, shellDeepMat);
  browL.position.set(-0.22, 0.45, 0.52);
  const browR = new THREE.Mesh(browGeo, shellDeepMat);
  browR.position.set(0.22, 0.45, 0.52);

  const mouth = new THREE.Mesh(new THREE.BoxGeometry(0.20, 0.055, 0.06), darkEyeMat);
  mouth.position.set(0, 0.04, 0.57);
  group.add(eyeL, eyeR, browL, browR, mouth);

  const antLGroup = new THREE.Group();
  antLGroup.position.set(-0.16, 0.62, 0.14);
  const antL = new THREE.Mesh(new THREE.CylinderGeometry(0.020, 0.030, 0.44, 8), shellDeepMat);
  antL.position.set(-0.08, 0.20, 0);
  antL.rotation.z = 0.30;
  antLGroup.add(antL);

  const antRGroup = new THREE.Group();
  antRGroup.position.set(0.16, 0.62, 0.14);
  const antR = new THREE.Mesh(new THREE.CylinderGeometry(0.020, 0.030, 0.44, 8), shellDeepMat);
  antR.position.set(0.08, 0.20, 0);
  antR.rotation.z = -0.30;
  antRGroup.add(antR);
  group.add(antLGroup, antRGroup);

  const clawL = new THREE.Group();
  clawL.position.set(-0.66, 0.06, 0.18);
  const armL = new THREE.Mesh(new THREE.CylinderGeometry(0.072, 0.082, 0.35, 10), shellDeepMat);
  armL.rotation.z = 0.9;
  const pincerLA = new THREE.Mesh(new THREE.SphereGeometry(0.19, 12, 10), shellMat);
  pincerLA.position.set(-0.24, 0.18, 0.10);
  pincerLA.scale.set(1.15, 0.75, 0.85);
  const pincerLB = new THREE.Mesh(new THREE.SphereGeometry(0.15, 12, 10), shellDeepMat);
  pincerLB.position.set(-0.22, 0.03, 0.10);
  pincerLB.scale.set(1.05, 0.55, 0.80);
  clawL.add(armL, pincerLA, pincerLB);

  const clawR = new THREE.Group();
  clawR.position.set(0.66, 0.06, 0.18);
  const armR = new THREE.Mesh(new THREE.CylinderGeometry(0.072, 0.082, 0.35, 10), shellDeepMat);
  armR.rotation.z = -0.9;
  const pincerRA = new THREE.Mesh(new THREE.SphereGeometry(0.19, 12, 10), shellMat);
  pincerRA.position.set(0.24, 0.18, 0.10);
  pincerRA.scale.set(1.15, 0.75, 0.85);
  const pincerRB = new THREE.Mesh(new THREE.SphereGeometry(0.15, 12, 10), shellDeepMat);
  pincerRB.position.set(0.22, 0.03, 0.10);
  pincerRB.scale.set(1.05, 0.55, 0.80);
  clawR.add(armR, pincerRA, pincerRB);
  group.add(clawL, clawR);

  const sweatGroup = new THREE.Group();
  sweatGroup.position.set(0.46, 0.42, 0.36);
  const sweatCone = new THREE.Mesh(new THREE.ConeGeometry(0.055, 0.11, 10), sweatMat);
  sweatCone.position.y = 0.04;
  const sweatBulb = new THREE.Mesh(new THREE.SphereGeometry(0.055, 10, 8), sweatMat);
  sweatBulb.position.y = -0.02;
  sweatGroup.add(sweatCone, sweatBulb);
  sweatGroup.visible = false;
  group.add(sweatGroup);

  const zzzGroup = new THREE.Group();
  const z1 = new THREE.Mesh(new THREE.SphereGeometry(0.056, 8, 8), zzzMats[0]);
  z1.position.set(0.44, 0.52, 0.30);
  const z2 = new THREE.Mesh(new THREE.SphereGeometry(0.066, 8, 8), zzzMats[1]);
  z2.position.set(0.50, 0.58, 0.25);
  const z3 = new THREE.Mesh(new THREE.SphereGeometry(0.076, 8, 8), zzzMats[2]);
  z3.position.set(0.56, 0.64, 0.20);
  zzzGroup.add(z1, z2, z3);
  zzzGroup.visible = false;
  group.add(zzzGroup);

  const zzzBubbles = [
    { mesh: z1, mat: zzzMats[0], baseX: 0.44, baseY: 0.52, baseZ: 0.30 },
    { mesh: z2, mat: zzzMats[1], baseX: 0.50, baseY: 0.58, baseZ: 0.25 },
    { mesh: z3, mat: zzzMats[2], baseX: 0.56, baseY: 0.64, baseZ: 0.20 }
  ];

  const halo = new THREE.Mesh(new THREE.TorusGeometry(0.92, 0.030, 8, 32), accentMat);
  halo.rotation.x = Math.PI * 0.42;
  halo.position.y = -0.05;
  group.add(halo);

  const orbGeo = new THREE.OctahedronGeometry(0.08, 0);
  const orb1 = new THREE.Mesh(orbGeo, accentMat);
  orb1.position.set(-0.86, 0.52, 0.20);
  const orb2 = new THREE.Mesh(orbGeo, accentMat);
  orb2.position.set(0.86, 0.48, -0.15);
  const orb3 = new THREE.Mesh(new THREE.OctahedronGeometry(0.065, 0), accentMat);
  orb3.position.set(-0.42, 0.92, 0.15);
  const orb4 = new THREE.Mesh(new THREE.OctahedronGeometry(0.065, 0), accentMat);
  orb4.position.set(0.45, 0.88, 0.18);
  group.add(orb1, orb2, orb3, orb4);

  return {
    type: 'clawy',
    group, eyeL, eyeR, pupilL, pupilR, heartL, heartR,
    browL, browR, mouth, antLGroup, antRGroup, clawL, clawR,
    tailGroup, sweatGroup, zzzGroup, zzzBubbles, halo, accentMat, shellMat,
    orb1, orb2, orb3, orb4
  };
}

function buildGuardianRig() {
  const group = new THREE.Group();
  const frameMat = new THREE.MeshStandardMaterial({ color: 0x1E293B, roughness: 0.30, metalness: 0.45 });
  const rimMat = new THREE.MeshStandardMaterial({ color: 0x2563EB, roughness: 0.28, metalness: 0.25 });
  const visorMat = new THREE.MeshStandardMaterial({ color: 0x0F172A, roughness: 0.18, metalness: 0.20 });
  const coreMat = new THREE.MeshStandardMaterial({ color: 0x4ADE80, emissive: 0x15803D, emissiveIntensity: 0.65, roughness: 0.20, metalness: 0.18 });

  const shieldShape = new THREE.Shape();
  shieldShape.moveTo(0, 0.86);
  shieldShape.lineTo(0.68, 0.56);
  shieldShape.lineTo(0.62, -0.14);
  shieldShape.quadraticCurveTo(0.46, -0.68, 0, -0.92);
  shieldShape.quadraticCurveTo(-0.46, -0.68, -0.62, -0.14);
  shieldShape.lineTo(-0.68, 0.56);
  shieldShape.closePath();

  const extrudeGeo = new THREE.ExtrudeGeometry(shieldShape, {
    depth: 0.24, bevelEnabled: true, bevelSegments: 2, steps: 1, bevelSize: 0.06, bevelThickness: 0.06
  });
  extrudeGeo.center();
  const shieldBody = new THREE.Mesh(extrudeGeo, frameMat);
  group.add(shieldBody);

  const doorPivot = new THREE.Group();
  doorPivot.position.set(-0.42, 0.04, 0.17);
  const ring = new THREE.Mesh(new THREE.TorusGeometry(0.46, 0.045, 10, 30), rimMat);
  ring.position.set(0.42, 0, 0);
  const lockBar = new THREE.Mesh(new THREE.BoxGeometry(0.18, 0.05, 0.05), rimMat);
  lockBar.position.set(0.84, 0, 0.02);
  doorPivot.add(ring, lockBar);
  group.add(doorPivot);

  const visor = new THREE.Mesh(new THREE.CylinderGeometry(0.38, 0.38, 0.08, 24), visorMat);
  visor.rotation.x = Math.PI / 2;
  visor.position.set(0, 0.04, 0.15);
  group.add(visor);

  const eyeGroup = new THREE.Group();
  eyeGroup.position.set(0, 0.06, 0.21);
  const eyeL = new THREE.Mesh(new THREE.SphereGeometry(0.082, 12, 10), coreMat);
  eyeL.position.set(-0.14, 0.04, 0);
  const eyeR = new THREE.Mesh(new THREE.SphereGeometry(0.082, 12, 10), coreMat);
  eyeR.position.set(0.14, 0.04, 0);
  const browL = new THREE.Mesh(new THREE.BoxGeometry(0.15, 0.032, 0.03), coreMat);
  browL.position.set(-0.14, 0.15, 0.01);
  const browR = new THREE.Mesh(new THREE.BoxGeometry(0.15, 0.032, 0.03), coreMat);
  browR.position.set(0.14, 0.15, 0.01);
  const visorSmile = new THREE.Mesh(new THREE.BoxGeometry(0.22, 0.035, 0.03), coreMat);
  visorSmile.position.set(0, -0.07, 0.01);
  const coreDiamond = new THREE.Mesh(new THREE.OctahedronGeometry(0.10, 0), coreMat);
  coreDiamond.position.set(0, -0.19, 0.01);
  eyeGroup.add(eyeL, eyeR, browL, browR, visorSmile, coreDiamond);
  group.add(eyeGroup);

  const waveArm = new THREE.Group();
  waveArm.position.set(0.84, -0.10, 0.12);
  const nodeGeo = new THREE.OctahedronGeometry(0.085, 0);
  const node1 = new THREE.Mesh(nodeGeo, rimMat);
  node1.position.set(-1.74, 0.45, 0.0);
  const node2 = new THREE.Mesh(nodeGeo, rimMat);
  node2.position.set(0.06, -0.10, 0.0);
  waveArm.add(node2);
  group.add(node1, waveArm);

  const orbitRing = new THREE.Mesh(new THREE.TorusGeometry(0.95, 0.028, 8, 32), coreMat);
  orbitRing.rotation.x = Math.PI * 0.38;
  group.add(orbitRing);

  return {
    type: 'guardian',
    group, eyeGroup, eyeL, eyeR, browL, browR, visorSmile, coreDiamond,
    doorPivot, orbitRing, node1, node2, waveArm, coreMat, frameMat, rimMat
  };
}

function rebuildSceneRig() {
  if (!rootGroup) return;
  if (activeRig) {
    rootGroup.remove(activeRig.group);
    disposeObject3D(activeRig.group);
    activeRig = null;
  }
  if (currentSceneName === 'smiley') {
    activeRig = buildSmileyRig();
  } else if (currentSceneName === 'bin') {
    activeRig = buildBinRig();
  } else if (currentSceneName === 'guardian') {
    activeRig = buildGuardianRig();
  } else {
    activeRig = buildClawyRig();
  }
  applyThemeColors();
  rootGroup.add(activeRig.group);
  sceneFadeTween.snap(0.0);
  sceneFadeTween.retarget(1.0, simTimeSec, 0.38);
  const tris = countTriangles(activeRig.group);
  notifyReady(tris);
}

function applyThemeColors() {
  if (!activeRig) return;
  if (activeRig.type === 'guardian') {
    activeRig.frameMat.color.setHex(isDarkTheme ? 0x263244 : 0x1E293B);
    activeRig.rimMat.color.setHex(isDarkTheme ? 0x60A5FA : 0x2563EB);
  } else if (activeRig.type === 'bin') {
    activeRig.bodyMat.color.setHex(0x2563EB);
    activeRig.bodyAccentMat.color.setHex(isDarkTheme ? 0x60A5FA : 0x3B82F6);
    activeRig.gunmetalMat.color.setHex(isDarkTheme ? 0x334155 : 0x1E293B);
    activeRig.recycleMat.color.setHex(isDarkTheme ? 0x4ADE80 : 0x2E7D5B);
  }
}

function blinkIntervalForState(emotionName, restPhase) {
  if (emotionName === 'sleepy') return null;
  if (emotionName === 'surprised') return 1.25 + blinkRng.nextRange(-0.18, 0.22);
  if (restPhase === 'REST') return 5.4 + blinkRng.nextRange(-0.4, 0.8);
  return 4.0 + blinkRng.nextRange(-0.5, 0.7);
}

function applyRigFrame(t, dt, forceImmediate) {
  if (!activeRig || !rootGroup) return;

  if (forceImmediate) {
    const target = EMOTION_WEIGHTS[currentEmotion] || EMOTION_WEIGHTS.idle;
    blended.bobAmp = target.bobAmp;
    blended.bobFreq = target.bobFreq;
    blended.tilt = target.tilt;
    blended.leanX = target.leanX;
    blended.raise = target.raise;
    blended.spin = target.spin;
    blended.pulse = target.pulse;
    blended.squint = target.squint;
    blended.browAngle = target.browAngle;
    blended.mouthOpen = target.mouthOpen;
    blended.mouthSmile = target.mouthSmile;
    blended.antennaWiggle = target.antennaWiggle;
    blended.clawJitter = target.clawJitter;
    blended.doorOpen = target.doorOpen;
    blended.fill = currentFillLevel;
    blended.sleepy = currentEmotion === 'sleepy' ? 1.0 : 0.0;
    blended.error = currentEmotion === 'error_shake' ? 1.0 : 0.0;
    blended.unlocked = currentEmotion === 'unlocked' ? 1.0 : 0.0;
    blended.scanning = currentEmotion === 'curious_scanning' ? 1.0 : 0.0;
    blended.color.copy(EMOTION_GLOW_COLORS[currentEmotion] || EMOTION_GLOW_COLORS.idle);
    rootGroup.scale.setScalar(1.0);
  } else {
    restCycle.update(t);
    blended.bobAmp = emotionTweens.bobAmp.sample(t);
    blended.bobFreq = emotionTweens.bobFreq.sample(t);
    blended.tilt = emotionTweens.tilt.sample(t);
    blended.leanX = emotionTweens.leanX.sample(t);
    blended.raise = emotionTweens.raise.sample(t);
    blended.spin = emotionTweens.spin.sample(t);
    blended.pulse = emotionTweens.pulse.sample(t);
    blended.squint = emotionTweens.squint.sample(t);
    blended.browAngle = emotionTweens.browAngle.sample(t);
    blended.mouthOpen = emotionTweens.mouthOpen.sample(t);
    blended.mouthSmile = emotionTweens.mouthSmile.sample(t);
    blended.antennaWiggle = emotionTweens.antennaWiggle.sample(t);
    blended.clawJitter = emotionTweens.clawJitter.sample(t);
    blended.doorOpen = emotionTweens.doorOpen.sample(t);
    blended.fill = fillTween.sample(t);
    blended.sleepy = emotionTweens.sleepyBlend.sample(t);
    blended.error = emotionTweens.errorBlend.sample(t);
    blended.unlocked = emotionTweens.unlockedBlend.sample(t);
    blended.scanning = emotionTweens.scanningBlend.sample(t);
    blended.color.copy(prevGlowColor).lerp(targetGlowColor, emotionTweens.colorT.sample(t));
    const fadeS = 0.88 + 0.12 * sceneFadeTween.sample(t);
    rootGroup.scale.setScalar(fadeS);
  }

  // Per-emotion blink rate (sleepy = 0, surprised = fast, REST = slow, ACTIVE = ~4s)
  let blinkFactor = 1.0;
  if (!forceImmediate) {
    const interval = blinkIntervalForState(currentEmotion, restCycle.phase);
    if (interval === null) {
      blinkProgress = 0;
      nextBlinkAt = t + 1.0;
    } else {
      if (nextBlinkAt - t > interval + 0.5) {
        nextBlinkAt = t + interval;
      }
      if (t >= nextBlinkAt) {
        blinkProgress += dt * 7.8;
        if (blinkProgress >= Math.PI) {
          blinkProgress = 0;
          nextBlinkAt = t + interval;
        } else {
          blinkFactor = Math.max(0.08, 1.0 - Math.sin(blinkProgress));
        }
      }
    }
  }

  const isSleepy = currentEmotion === 'sleepy' || blended.sleepy > 0.5;
  const mouthCycle = (t % 1.5) / 1.5;
  const mouthBreath = forceImmediate
    ? 0.35
    : easeInOutSine(mouthCycle < 0.5 ? mouthCycle * 2.0 : (1.0 - mouthCycle) * 2.0);

  // Subtle sleepy head nod-off downward + wake-snap every 9.0s (within 8-10s band)
  let sleepNodX = 0;
  if (blended.sleepy > 0.01 && !forceImmediate) {
    const nodPhase = (t % 9.0) / 9.0;
    const drift = nodPhase < 0.84
      ? easeInOutSine(nodPhase / 0.84) * 0.18
      : (1.0 - easeOutBack((nodPhase - 0.84) / 0.16)) * 0.18;
    sleepNodX = blended.sleepy * (0.14 + drift);
  } else if (blended.sleepy > 0.01) {
    sleepNodX = blended.sleepy * 0.22;
  }

  const tapJumpY = tapPulseTime > 0 && !forceImmediate
    ? Math.sin(clamp01(1.0 - tapPulseTime / 0.68) * Math.PI) * 0.13
    : 0;

  if (activeRig.type === 'smiley') {
    const isErrorShake = currentEmotion === 'error_shake';
    const isUnlocked = currentEmotion === 'unlocked';

    // Wrong PIN: ±0.22 rad over 3 decaying oscillations
    let headShakeYaw = 0;
    let headShakeX = 0;
    if (shakeTime > 0 && !forceImmediate) {
      const shakeProgress = clamp01(1.0 - shakeTime / 0.72);
      const decay = 1.0 - shakeProgress;
      headShakeYaw = Math.sin(shakeProgress * Math.PI * 2.0 * 3.0) * 0.22 * decay;
      headShakeX = headShakeYaw * 0.24;
    }

    // Correct PIN: crisp double-bounce over 1.2s
    let unlockBounce = 0;
    if (unlockBoostTime > 0 && !forceImmediate) {
      const unlockProgress = clamp01(1.0 - unlockBoostTime / 1.2);
      unlockBounce = Math.abs(Math.sin(unlockProgress * Math.PI * 2.0)) * 0.16 * (1.0 - 0.3 * unlockProgress);
    }

    const idleBreathAmp = isUnlocked || isErrorShake ? 1.0 : restCycle.breathAmp;
    const idleSwayAmp = isUnlocked || isErrorShake || isSleepy ? 0.0 : restCycle.swayAmp;
    const swayY = forceImmediate ? 0 : (Math.sin(t * 0.85) * 0.05 * idleSwayAmp + restCycle.lookOffset * 0.45);
    const bounceY = forceImmediate
      ? (isSleepy ? -0.06 : 0)
      : (blended.sleepy * (-0.06 + Math.sin(t * 0.8) * 0.008) +
        (1.0 - blended.sleepy) * (Math.sin(t * blended.bobFreq) * blended.bobAmp * idleBreathAmp) +
        unlockBounce + tapJumpY);

    rootGroup.position.set(headShakeX, bounceY, 0);
    rootGroup.rotation.y = headShakeYaw + smoothPointerX * 0.32 + swayY;
    rootGroup.rotation.x = sleepNodX + (1.0 - blended.sleepy) * (-smoothPointerY * 0.20 + blended.leanX * 0.65);
    rootGroup.rotation.z = blended.tilt * 0.6 * (1.0 - blended.sleepy * 0.5);

    // Dim slightly when sleepy via smooth lerp
    const sleepyHue = 1.0 - 0.17 * blended.sleepy;
    activeRig.headMat.color.setRGB(sleepyHue, 0.851 * sleepyHue, 0.40 * sleepyHue);

    const showOpenEyes = !isUnlocked && !isSleepy;
    activeRig.openEyesGroup.visible = showOpenEyes;
    activeRig.happyEyesGroup.visible = isUnlocked || blended.unlocked > 0.15;
    activeRig.sleepyEyesGroup.visible = isSleepy || blended.sleepy > 0.25;
    activeRig.zzzGroup.visible = isSleepy;

    if (activeRig.happyEyesGroup.visible) {
      const hs = isUnlocked ? (0.72 + 0.28 * Math.max(blended.unlocked, 0.4)) : blended.unlocked;
      activeRig.happyEyesGroup.scale.setScalar(Math.max(0.05, hs));
    }
    if (activeRig.sleepyEyesGroup.visible) {
      activeRig.sleepyEyesGroup.scale.setScalar(Math.max(0.1, isSleepy ? 1.0 : blended.sleepy));
    }

    if (activeRig.openEyesGroup.visible) {
      const eyeScaleY = Math.max(0.10, blinkFactor);
      activeRig.eyeL.scale.y = eyeScaleY;
      activeRig.eyeR.scale.y = eyeScaleY;
      const trackX = smoothPointerX * 0.045 + restCycle.lookOffset * 0.25;
      const trackY = smoothPointerY * 0.036 + (currentEmotion === 'typing' ? -0.025 : 0);
      activeRig.eyeL.position.set(-0.24 + trackX, 0.14 + trackY, 0.64);
      activeRig.eyeR.position.set(0.24 + trackX, 0.14 + trackY, 0.64);
    }

    activeRig.browL.visible = isErrorShake || blended.error > 0.15;
    activeRig.browR.visible = isErrorShake || blended.error > 0.15;
    if (activeRig.browL.visible) {
      const bWeight = isErrorShake ? Math.max(0.35, blended.error) : blended.error;
      activeRig.browL.rotation.z = Math.PI / 2 - 0.30 * bWeight;
      activeRig.browR.rotation.z = Math.PI / 2 + 0.30 * bWeight;
    }

    activeRig.smileArc.visible = !isErrorShake && !isSleepy;
    activeRig.frownArc.visible = isErrorShake || blended.error > 0.25;
    activeRig.sleepyMouth.visible = isSleepy || blended.sleepy > 0.25;

    if (activeRig.smileArc.visible) {
      const smileScale = 1.0 + 0.24 * blended.unlocked;
      activeRig.smileArc.scale.set(smileScale, smileScale, 1.0);
    }
    if (activeRig.frownArc.visible) {
      const frownS = isErrorShake ? Math.max(0.4, blended.error) : blended.error;
      activeRig.frownArc.scale.setScalar(Math.max(0.05, frownS));
    }
    if (activeRig.sleepyMouth.visible) {
      const sleepS = isSleepy ? Math.max(0.4, blended.sleepy) : blended.sleepy;
      activeRig.sleepyMouth.scale.set(
        (0.95 + mouthBreath * 0.18) * sleepS,
        (0.42 + mouthBreath * 0.92) * sleepS,
        0.58 * sleepS
      );
    }

    if (activeRig.zzzGroup.visible) {
      updateZzzBubbles(activeRig.zzzBubbles, t, currentLockoutSeconds, forceImmediate);
    }
    return;
  }

  if (activeRig.type === 'bin') {
    const isScanning = currentEmotion === 'curious_scanning';
    const isJoyful = currentEmotion === 'joyful';
    const isProud = currentEmotion === 'proud';
    const isWorried = currentEmotion === 'worried' || blended.fill >= 0.90;

    // Bin rest cycle: ACTIVE (3-6s sway + look + full breath) -> REST (2-4s 30% breath only, zero sway)
    const activeMotion = isScanning || isJoyful || isWorried;
    const binBreathAmp = activeMotion ? 1.0 : restCycle.breathAmp;
    const binSwayAmp = activeMotion || isSleepy ? 0.0 : restCycle.swayAmp;
    const binLookYaw = activeMotion || isSleepy ? 0.0 : restCycle.lookOffset;

    const worriedWobble = isWorried && !forceImmediate && !isSleepy
      ? Math.sin(t * 14.0) * 0.08
      : 0;

    // Scan shake with decaying envelope (0 -> max -> 0 per pulse cycle)
    let scanShakeX = 0;
    if ((isScanning || blended.scanning > 0.05) && !forceImmediate) {
      const scanCycleP = (t % 1.4) / 1.4;
      const scanEnv = Math.max(0, Math.sin(scanCycleP * Math.PI)) * (1.0 - 0.35 * scanCycleP);
      scanShakeX = Math.sin(t * 28.0) * 0.062 * scanEnv * (isScanning ? Math.max(0.3, blended.scanning) : blended.scanning);
    }

    const bounceY = forceImmediate
      ? (isSleepy ? -0.05 : 0)
      : (blended.sleepy * (-0.05 + Math.sin(t * 0.85) * 0.004) +
        (1.0 - blended.sleepy) * (Math.sin(t * blended.bobFreq) * blended.bobAmp * binBreathAmp) +
        tapJumpY);

    rootGroup.position.set(scanShakeX, bounceY, 0);
    rootGroup.rotation.y = smoothPointerX * 0.36 + (forceImmediate ? 0 : (Math.sin(t * 0.9) * 0.12 * binSwayAmp + binLookYaw));
    rootGroup.rotation.x = sleepNodX * 0.65 + (1.0 - blended.sleepy) * (-smoothPointerY * 0.20 + blended.leanX * 0.55);
    rootGroup.rotation.z = blended.tilt * 0.5 + worriedWobble;

    // Color dimming on sleepy / crimson overflow highlight (zero allocations)
    if (isSleepy) {
      activeRig.bodyMat.color.setHex(0x475569);
      activeRig.bodyAccentMat.color.setHex(0x64748B);
    } else if (isWorried) {
      activeRig.bodyMat.color.setHex(0x2563EB);
      activeRig.bodyAccentMat.color.setHex(0xF87171);
    } else {
      activeRig.bodyMat.color.setHex(0x2563EB);
      activeRig.bodyAccentMat.color.setHex(isDarkTheme ? 0x60A5FA : 0x3B82F6);
    }

    // Lid angle: empty/proud, scanning pulse, worried rattle, joyful flip, sleepy breath, tap easeOutBack overshoot
    const emptyBin = blended.fill < 0.10 || isProud;
    let lidAngle = 0;
    if (emptyBin) {
      lidAngle = -0.68;
    } else if (isScanning) {
      lidAngle = -0.28 - Math.abs(Math.sin(t * 6.0)) * 0.14;
    } else if (isWorried) {
      lidAngle = -0.32 - (forceImmediate ? 0 : Math.abs(Math.sin(t * 22.0)) * 0.24);
    } else if (isSleepy) {
      lidAngle = -0.04 * mouthBreath;
    }
    if (isJoyful && joyfulFlyTime > 0 && !forceImmediate) {
      const flipProgress = 1.0 - Math.min(1.0, joyfulFlyTime / 2.6);
      lidAngle = -1.15 - Math.sin(flipProgress * Math.PI * 3.0) * 0.35;
    } else if (tapPulseTime > 0 && !forceImmediate) {
      const tapP = clamp01(1.0 - tapPulseTime / 0.68);
      const popAngle = tapP < 0.45
        ? -0.85 * easeOutBack(tapP / 0.45)
        : -0.85 * (1.0 - easeInOutCubic((tapP - 0.45) / 0.55));
      lidAngle = Math.min(lidAngle, popAngle);
    }
    activeRig.lidPivot.rotation.x = lidAngle;

    // Papers driven by 1.0s fill morph & joyful parabolic fly-out animation
    const flyActive = isJoyful && joyfulFlyTime > 0 && !forceImmediate;
    const flyNorm = flyActive ? (1.0 - joyfulFlyTime / 2.6) : 0;
    const effectiveVisibleThreshold = isProud ? -1 : (isJoyful && !flyActive ? -1 : blended.fill);

    for (let i = 0; i < activeRig.papers.length; i++) {
      const p = activeRig.papers[i];
      if (flyActive) {
        const delayNorm = i * 0.048;
        const u = clamp01((flyNorm - delayNorm) / 0.52);
        p.mesh.visible = u < 0.98 && p.threshold <= Math.max(0.35, blended.fill + 0.15);
        if (p.mesh.visible) {
          const sideSign = i % 2 === 0 ? -1 : 1;
          const vx = p.basePos.x * 2.4 + sideSign * 0.18;
          const vz = p.basePos.z * 2.2;
          const vy = 2.65;
          const gravity = 2.90;
          p.mesh.position.set(
            p.basePos.x + vx * u,
            p.basePos.y + vy * u - 0.5 * gravity * u * u,
            p.basePos.z + vz * u
          );
          p.mesh.rotation.x += dt * (4.2 + (i % 3) * 1.1);
          p.mesh.rotation.y += dt * (3.8 + (i % 2) * 1.4);
          p.mesh.scale.setScalar(Math.max(0.05, 1.0 - easeInOutCubic(u) * 0.92));
        }
      } else {
        const span = 0.07;
        const fillStrength = clamp01((effectiveVisibleThreshold - (p.threshold - span)) / span);
        const visible = effectiveVisibleThreshold >= p.threshold - span * 0.5 && effectiveVisibleThreshold >= 0.02;
        p.mesh.visible = visible;
        if (visible) {
          p.mesh.scale.setScalar(Math.max(0.12, easeInOutCubic(fillStrength)));
          if (isScanning && !forceImmediate) {
            const swirlA = t * 5.5 + i * 0.9;
            p.mesh.position.set(
              p.basePos.x + Math.cos(swirlA) * 0.05,
              p.basePos.y + Math.abs(Math.sin(swirlA)) * 0.06,
              p.basePos.z + Math.sin(swirlA) * 0.05
            );
          } else {
            p.mesh.position.copy(p.basePos);
          }
        }
      }
    }

    // Sparkles for empty (<10%), proud, or joyful
    const showSparkles = emptyBin || isJoyful;
    for (let i = 0; i < activeRig.sparkles.length; i++) {
      const sp = activeRig.sparkles[i];
      sp.mesh.visible = showSparkles && !isSleepy;
      if (sp.mesh.visible && !forceImmediate) {
        sp.mesh.position.y = sp.basePos.y + Math.sin(t * 3.2 + i * 1.4) * 0.12;
        sp.mesh.rotation.y += dt * (isJoyful ? 4.0 : 2.0);
        const sc = 0.85 + Math.sin(t * 4.2 + i) * 0.25;
        sp.mesh.scale.setScalar(sc);
      }
    }

    activeRig.zzzGroup.visible = isSleepy;
    if (activeRig.zzzGroup.visible) {
      updateZzzBubbles(activeRig.zzzBubbles, t, currentLockoutSeconds, forceImmediate);
    }
    return;
  }

  // Legacy scenes ('clawy' / 'guardian') also use restCycle (no constant full-amplitude loop)
  const legacyBreathAmp = currentEmotion === 'idle' ? restCycle.breathAmp : 1.0;
  const legacySwayAmp = currentEmotion === 'idle' ? restCycle.swayAmp : 1.0;
  const shakeX = shakeTime > 0 ? Math.sin(t * 48) * 0.14 * (shakeTime / 0.72) : 0;
  const bounceY = forceImmediate
    ? 0
    : Math.sin(t * blended.bobFreq) * blended.bobAmp * legacyBreathAmp + tapJumpY;

  rootGroup.position.set(shakeX, bounceY, 0);
  rootGroup.rotation.y = smoothPointerX * 0.36 + (forceImmediate ? 0 : Math.sin(t * 0.9) * 0.09 * legacySwayAmp);
  rootGroup.rotation.x = -smoothPointerY * 0.22 + blended.leanX + sleepNodX * 0.5;
  rootGroup.rotation.z = blended.tilt;

  const isHeartEyes = currentEmotion === 'joyful' && currentIntensity >= 2.0;

  if (activeRig.type === 'clawy') {
    const eyeScaleY = Math.max(0.08, blended.squint * blinkFactor);
    activeRig.eyeL.scale.y = isHeartEyes ? 0.15 : eyeScaleY;
    activeRig.eyeR.scale.y = isHeartEyes ? 0.15 : eyeScaleY;
    activeRig.heartL.visible = isHeartEyes;
    activeRig.heartR.visible = isHeartEyes;
    if (isHeartEyes) {
      const heartPulse = 1.0 + Math.sin(t * 7.0) * 0.12;
      activeRig.heartL.scale.set(heartPulse, heartPulse, 1);
      activeRig.heartR.scale.set(heartPulse, heartPulse, 1);
    }

    const scanOffsetX = currentEmotion === 'curious_scanning' ? Math.sin(t * 5.2) * 0.032 : 0;
    activeRig.pupilL.position.x = smoothPointerX * 0.038 + scanOffsetX;
    activeRig.pupilL.position.y = smoothPointerY * 0.032;
    activeRig.pupilR.position.x = smoothPointerX * 0.038 + scanOffsetX;
    activeRig.pupilR.position.y = smoothPointerY * 0.032;

    activeRig.browL.rotation.z = blended.browAngle;
    activeRig.browR.rotation.z = -blended.browAngle;
    activeRig.browL.position.y = 0.45 + Math.max(0, blended.browAngle) * 0.05;
    activeRig.browR.position.y = 0.45 + Math.max(0, blended.browAngle) * 0.05;

    activeRig.mouth.scale.y = 0.8 + blended.mouthOpen * 1.4;
    activeRig.mouth.scale.x = 0.75 + Math.max(0, blended.mouthSmile) * 0.45;
    activeRig.mouth.position.y = 0.04 + blended.mouthSmile * 0.025;

    const antOsc = forceImmediate ? 0 : Math.sin(t * 7.5) * blended.antennaWiggle * legacyBreathAmp;
    activeRig.antLGroup.rotation.z = antOsc;
    activeRig.antRGroup.rotation.z = -antOsc;

    const jitter = forceImmediate ? 0 : Math.sin(t * 36.0) * 0.12 * blended.clawJitter;
    const wave = forceImmediate ? 0 : Math.sin(t * 4.5) * (0.10 + tapBoost * 0.45 + Math.max(0, blended.raise) * 0.20) * legacyBreathAmp;
    const proudBoost = currentEmotion === 'proud' ? 0.35 : 0;
    activeRig.clawL.rotation.z = -blended.raise * 0.50 - wave + jitter;
    activeRig.clawR.rotation.z = blended.raise * 0.50 + wave + proudBoost - jitter;
    activeRig.tailGroup.rotation.x = forceImmediate ? 0 : Math.sin(t * 2.4) * 0.12 * legacyBreathAmp;
    activeRig.halo.rotation.z += dt * blended.spin;

    const showConfetti = currentEmotion === 'joyful' || currentEmotion === 'proud';
    activeRig.orb1.position.y = 0.46 + (forceImmediate ? 0 : Math.sin(t * 2.4) * 0.12 * legacyBreathAmp);
    activeRig.orb2.position.y = 0.42 + (forceImmediate ? 0 : Math.cos(t * 2.6) * 0.12 * legacyBreathAmp);
    activeRig.orb3.visible = showConfetti;
    activeRig.orb4.visible = showConfetti;
    if (showConfetti) {
      activeRig.orb3.position.y = 0.84 + Math.sin(t * 3.8) * 0.14;
      activeRig.orb4.position.y = 0.80 + Math.cos(t * 3.5) * 0.14;
      activeRig.orb3.rotation.y += dt * 2.4;
      activeRig.orb4.rotation.y -= dt * 2.4;
    }

    activeRig.sweatGroup.visible = currentEmotion === 'worried';
    if (activeRig.sweatGroup.visible && !forceImmediate) {
      activeRig.sweatGroup.position.y = 0.42 - ((t * 0.35) % 0.12);
    }

    activeRig.zzzGroup.visible = isSleepy;
    if (activeRig.zzzGroup.visible) {
      updateZzzBubbles(activeRig.zzzBubbles, t, currentLockoutSeconds, forceImmediate);
    }

    activeRig.accentMat.color.copy(blended.color);
    activeRig.accentMat.emissive.copy(blended.color);
    activeRig.accentMat.emissiveIntensity = 0.25 + blended.pulse * 0.65;
  } else {
    activeRig.eyeL.scale.y = Math.max(0.10, blended.squint * blinkFactor);
    activeRig.eyeR.scale.y = Math.max(0.10, blended.squint * blinkFactor);
    activeRig.eyeGroup.position.x = smoothPointerX * 0.045;
    activeRig.eyeGroup.position.y = 0.06 + smoothPointerY * 0.04;
    activeRig.browL.rotation.z = blended.browAngle;
    activeRig.browR.rotation.z = -blended.browAngle;
    activeRig.visorSmile.scale.x = 0.65 + Math.max(0, blended.mouthSmile) * 0.65;
    activeRig.visorSmile.position.y = -0.07 + blended.mouthSmile * 0.02;

    const rattle = currentEmotion === 'error_shake' && !forceImmediate ? Math.sin(t * 42) * 0.12 : 0;
    activeRig.doorPivot.rotation.y = -blended.doorOpen * 0.85 + rattle;

    activeRig.coreDiamond.rotation.y += dt * (1.2 + blended.spin);
    activeRig.orbitRing.rotation.z += dt * blended.spin;
    activeRig.node1.position.y = 0.35 + (forceImmediate ? 0 : Math.sin(t * 2.3) * 0.10 * legacyBreathAmp);
    const waveRot = (currentEmotion === 'inviting_wave' || tapBoost > 0.05) && !forceImmediate
      ? Math.sin(t * 5.2) * 0.35
      : 0;
    activeRig.waveArm.rotation.z = waveRot;
    activeRig.node2.position.y = -0.10 + (forceImmediate ? 0 : Math.cos(t * 2.3) * 0.10 * legacyBreathAmp);
    activeRig.coreMat.color.copy(blended.color);
    activeRig.coreMat.emissive.copy(blended.color);
    activeRig.coreMat.emissiveIntensity = 0.35 + blended.pulse * 0.75;
  }
}

function initWebGL() {
  try {
    renderer = new THREE.WebGLRenderer({
      canvas,
      alpha: true,
      antialias: allowAntialias,
      powerPreference: 'low-power'
    });
    renderer.outputColorSpace = THREE.SRGBColorSpace;
    renderer.shadowMap.enabled = false;
    renderer.setClearColor(0x000000, 0);
    const dpr = Math.min(window.devicePixelRatio || 1, 1.5);
    renderer.setPixelRatio(dpr);

    scene = new THREE.Scene();
    camera = new THREE.PerspectiveCamera(34, 1, 0.1, 20);
    camera.position.set(0, 0.08, 4.1);

    const hemi = new THREE.HemisphereLight(0xF8FAFC, 0x334155, 1.18);
    scene.add(hemi);
    const key = new THREE.DirectionalLight(0xFFFFFF, 1.35);
    key.position.set(2.2, 3.1, 3.6);
    scene.add(key);
    const rim = new THREE.DirectionalLight(0x60A5FA, 0.65);
    rim.position.set(-2.5, -1.2, -2.0);
    scene.add(rim);

    rootGroup = new THREE.Group();
    scene.add(rootGroup);

    handleResize();
    rebuildSceneRig();

    if (!renderer.getContext()) {
      throw new Error('No WebGL rendering context');
    }

    startEpochMs = performance.now();
    lastFrameMs = startEpochMs;
    simTimeSec = 0;
    if (isStaticMode) {
      applyRigFrame(0, 0.016, true);
      renderer.render(scene, camera);
    } else {
      animate(lastFrameMs);
    }
  } catch (err) {
    notifyError(err && err.message ? err.message : err);
  }
}

function handleResize() {
  if (!renderer || !camera || !canvas) return;
  const w = Math.max(canvas.clientWidth || window.innerWidth || 160, 1);
  const h = Math.max(canvas.clientHeight || window.innerHeight || 160, 1);
  renderer.setSize(w, h, false);
  camera.aspect = w / h;
  camera.updateProjectionMatrix();
}

function animate(nowMs) {
  if (isDisposed) return;
  rafId = window.requestAnimationFrame(animate);
  if (isPaused || document.hidden || isStaticMode) return;

  // 30 FPS cap
  const elapsed = nowMs - lastFrameMs;
  if (elapsed < 33.3) return;
  const dt = Math.min(elapsed / 1000, 0.08);
  lastFrameMs = nowMs;
  simTimeSec += dt;

  smoothPointerX += (pointerX - smoothPointerX) * Math.min(1, dt * 8);
  smoothPointerY += (pointerY - smoothPointerY) * Math.min(1, dt * 8);
  tapBoost = Math.max(0, tapBoost - dt * 2.6);
  if (tapPulseTime > 0) {
    tapPulseTime = Math.max(0, tapPulseTime - dt);
  }
  if (shakeTime > 0) {
    shakeTime = Math.max(0, shakeTime - dt);
  }
  if (unlockBoostTime > 0) {
    unlockBoostTime = Math.max(0, unlockBoostTime - dt);
  }
  if (joyfulFlyTime > 0) {
    joyfulFlyTime = Math.max(0, joyfulFlyTime - dt);
  }

  applyRigFrame(simTimeSec, dt, false);
  renderer.render(scene, camera);
}

function onPointerMove(e) {
  const rect = canvas.getBoundingClientRect();
  if (rect.width > 0 && rect.height > 0) {
    pointerX = ((e.clientX - rect.left) / rect.width) * 2 - 1;
    pointerY = -(((e.clientY - rect.top) / rect.height) * 2 - 1);
  }
}

function onPointerDown(e) {
  pointerDownPos = { x: e.clientX, y: e.clientY };
  const rect = canvas.getBoundingClientRect();
  if (rect.width > 0 && rect.height > 0) {
    pointerX = ((e.clientX - rect.left) / rect.width) * 2 - 1;
    pointerY = -(((e.clientY - rect.top) / rect.height) * 2 - 1);
  }
  tapBoost = 1.0;
  tapPulseTime = 0.68;
}

function onPointerUp(e) {
  if (pointerDownPos) {
    const dx = e.clientX - pointerDownPos.x;
    const dy = e.clientY - pointerDownPos.y;
    if (dx * dx + dy * dy <= 144) {
      tapBoost = 1.0;
      tapPulseTime = 0.68;
      notifyTap();
    }
  }
  pointerDownPos = null;
}

function onPointerLeave() {
  pointerX = 0;
  pointerY = 0;
  pointerDownPos = null;
}

function onVisibilityChange() {
  if (!document.hidden) {
    lastFrameMs = performance.now();
  }
}

canvas.addEventListener('pointermove', onPointerMove);
canvas.addEventListener('pointerdown', onPointerDown);
canvas.addEventListener('pointerup', onPointerUp);
canvas.addEventListener('pointerleave', onPointerLeave);
window.addEventListener('resize', handleResize);
document.addEventListener('visibilitychange', onVisibilityChange);

window.MascotBridge = {
  setScene(nextScene) {
    const normalized = String(nextScene || 'clawy').toLowerCase();
    if (normalized !== currentSceneName) {
      currentSceneName = normalized;
      rebuildSceneRig();
      if (isStaticMode && renderer && scene && camera) {
        applyRigFrame(0, 0.016, true);
        renderer.render(scene, camera);
      }
    }
  },
  setEmotion(nextEmotion, intensity = 1.0) {
    const normalized = normalizeEmotionName(nextEmotion);
    const changed = normalized !== currentEmotion;
    currentEmotion = normalized;
    currentIntensity = clampIntensity(Number(intensity));
    retargetEmotionTweens(normalized, simTimeSec);
    if (normalized === 'error_shake') {
      shakeTime = 0.72;
    } else if (normalized === 'unlocked') {
      unlockBoostTime = 1.25;
      tapBoost = 1.0;
    } else if (normalized === 'joyful') {
      if (changed) joyfulFlyTime = 2.6;
      tapBoost = 1.0;
      tapPulseTime = 0.68;
    } else if (normalized === 'surprised') {
      tapBoost = 1.0;
      tapPulseTime = 0.68;
    }
    if (isStaticMode && renderer && scene && camera) {
      applyRigFrame(0, 0.016, true);
      renderer.render(scene, camera);
    }
  },
  setFillLevel(fraction) {
    currentFillLevel = clampFill(Number(fraction));
    fillTween.retarget(currentFillLevel, simTimeSec, 1.0);
    if (isStaticMode && renderer && scene && camera) {
      fillTween.snap(currentFillLevel);
      applyRigFrame(0, 0.016, true);
      renderer.render(scene, camera);
    }
  },
  setLockoutSeconds(seconds) {
    currentLockoutSeconds = clampLockoutSeconds(Number(seconds));
    if (isStaticMode && renderer && scene && camera && activeRig && activeRig.zzzBubbles) {
      updateZzzBubbles(activeRig.zzzBubbles, simTimeSec, currentLockoutSeconds, true);
      renderer.render(scene, camera);
    }
  },
  setDarkTheme(dark) {
    isDarkTheme = Boolean(dark);
    applyThemeColors();
    if (isStaticMode && renderer && scene && camera) {
      renderer.render(scene, camera);
    }
  },
  triggerTap() {
    tapBoost = 1.0;
    tapPulseTime = 0.68;
    notifyTap();
  },
  pause() {
    isPaused = true;
  },
  resume() {
    isPaused = false;
    lastFrameMs = performance.now();
  },
  getTriangleCount() {
    return activeRig ? countTriangles(activeRig.group) : 0;
  },
  dispose() {
    if (isDisposed) return;
    isDisposed = true;
    if (rafId) window.cancelAnimationFrame(rafId);
    canvas.removeEventListener('pointermove', onPointerMove);
    canvas.removeEventListener('pointerdown', onPointerDown);
    canvas.removeEventListener('pointerup', onPointerUp);
    canvas.removeEventListener('pointerleave', onPointerLeave);
    window.removeEventListener('resize', handleResize);
    document.removeEventListener('visibilitychange', onVisibilityChange);
    if (activeRig) {
      disposeObject3D(activeRig.group);
      activeRig = null;
    }
    if (renderer) {
      renderer.dispose();
      renderer = null;
    }
  }
};

initWebGL();
