import * as THREE from './three.module.min.js';

const params = new URLSearchParams(window.location.search);

// Orange-free palette: Emoji Yellow #FFD966 (smiley face only), Cobalt Blue, Emerald Green, Crimson Red, Gunmetal/Slate
const EMOTION_WEIGHTS = {
  idle: {
    bobAmp: 0.05, bobFreq: 1.8, tilt: 0.02, leanX: 0.0, raise: 0.0,
    spin: 0.28, pulse: 0.22, squint: 1.0, browAngle: 0.0, mouthOpen: 0.12,
    mouthSmile: 0.35, antennaWiggle: 0.08, clawJitter: 0.0, doorOpen: 0.0,
    glow: 0x2563EB
  },
  curious_scanning: {
    bobAmp: 0.04, bobFreq: 3.2, tilt: 0.10, leanX: 0.06, raise: 0.32,
    spin: 1.9, pulse: 0.80, squint: 0.92, browAngle: 0.12, mouthOpen: 0.25,
    mouthSmile: 0.15, antennaWiggle: 0.62, clawJitter: 0.0, doorOpen: 0.25,
    glow: 0x2563EB
  },
  worried: {
    bobAmp: 0.025, bobFreq: 1.8, tilt: -0.09, leanX: -0.04, raise: -0.20,
    spin: 0.18, pulse: 0.65, squint: 0.78, browAngle: 0.30, mouthOpen: 0.32,
    mouthSmile: -0.42, antennaWiggle: 0.16, clawJitter: 1.0, doorOpen: 0.15,
    glow: 0xC62828
  },
  surprised: {
    bobAmp: 0.09, bobFreq: 3.4, tilt: 0.02, leanX: -0.06, raise: 0.72,
    spin: 1.05, pulse: 0.85, squint: 1.24, browAngle: 0.32, mouthOpen: 0.95,
    mouthSmile: 0.0, antennaWiggle: 0.42, clawJitter: 0.0, doorOpen: 0.35,
    glow: 0x60A5FA
  },
  determined: {
    bobAmp: 0.045, bobFreq: 2.3, tilt: -0.04, leanX: 0.08, raise: 0.45,
    spin: 0.75, pulse: 0.65, squint: 0.88, browAngle: -0.28, mouthOpen: 0.16,
    mouthSmile: 0.45, antennaWiggle: 0.22, clawJitter: 0.0, doorOpen: 0.0,
    glow: 0x2563EB
  },
  joyful: {
    bobAmp: 0.13, bobFreq: 4.4, tilt: 0.06, leanX: -0.02, raise: 0.88,
    spin: 1.6, pulse: 1.0, squint: 1.12, browAngle: 0.16, mouthOpen: 0.45,
    mouthSmile: 0.95, antennaWiggle: 0.38, clawJitter: 0.0, doorOpen: 0.90,
    glow: 0x4ADE80
  },
  proud: {
    bobAmp: 0.065, bobFreq: 2.2, tilt: -0.04, leanX: -0.04, raise: 0.62,
    spin: 0.68, pulse: 0.74, squint: 1.05, browAngle: -0.10, mouthOpen: 0.22,
    mouthSmile: 0.85, antennaWiggle: 0.18, clawJitter: 0.0, doorOpen: 0.65,
    glow: 0x2E7D5B
  },
  sad: {
    bobAmp: 0.02, bobFreq: 1.1, tilt: -0.08, leanX: 0.16, raise: -0.45,
    spin: 0.10, pulse: 0.20, squint: 0.70, browAngle: 0.34, mouthOpen: 0.10,
    mouthSmile: -0.58, antennaWiggle: 0.04, clawJitter: 0.0, doorOpen: 0.0,
    glow: 0x64748B
  },
  sleepy: {
    bobAmp: 0.008, bobFreq: 0.75, tilt: 0.08, leanX: 0.24, raise: -0.35,
    spin: 0.04, pulse: 0.12, squint: 0.18, browAngle: 0.06, mouthOpen: 0.30,
    mouthSmile: 0.05, antennaWiggle: 0.02, clawJitter: 0.0, doorOpen: 0.0,
    glow: 0x94A3B8
  },
  typing: {
    bobAmp: 0.03, bobFreq: 2.1, tilt: 0.03, leanX: 0.14, raise: 0.18,
    spin: 0.45, pulse: 0.58, squint: 0.96, browAngle: -0.08, mouthOpen: 0.12,
    mouthSmile: 0.28, antennaWiggle: 0.14, clawJitter: 0.0, doorOpen: 0.0,
    glow: 0x2563EB
  },
  error_shake: {
    bobAmp: 0.02, bobFreq: 2.0, tilt: -0.05, leanX: -0.03, raise: -0.15,
    spin: 0.12, pulse: 0.95, squint: 0.78, browAngle: -0.34, mouthOpen: 0.25,
    mouthSmile: -0.60, antennaWiggle: 0.10, clawJitter: 0.8, doorOpen: 0.0,
    glow: 0xC62828
  },
  unlocked: {
    bobAmp: 0.12, bobFreq: 3.6, tilt: 0.02, leanX: -0.04, raise: 0.78,
    spin: 1.2, pulse: 1.0, squint: 1.12, browAngle: 0.14, mouthOpen: 0.38,
    mouthSmile: 1.0, antennaWiggle: 0.30, clawJitter: 0.0, doorOpen: 1.0,
    glow: 0x4ADE80
  },
  inviting_wave: {
    bobAmp: 0.075, bobFreq: 2.5, tilt: -0.05, leanX: 0.0, raise: 0.55,
    spin: 0.55, pulse: 0.62, squint: 1.08, browAngle: 0.12, mouthOpen: 0.24,
    mouthSmile: 0.75, antennaWiggle: 0.25, clawJitter: 0.0, doorOpen: 0.25,
    glow: 0x2563EB
  }
};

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

let currentSceneName = (params.get('scene') || 'clawy').toLowerCase();
let currentEmotion = normalizeEmotionName(params.get('emotion') || 'idle');
let currentIntensity = clampIntensity(parseFloat(params.get('intensity') || '1'));
let currentFillLevel = clampFill(parseFloat(params.get('fill') || '0.35'));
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
let lastFrameMs = 0;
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

const initialWeight = EMOTION_WEIGHTS[currentEmotion] || EMOTION_WEIGHTS.idle;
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
  color: new THREE.Color(initialWeight.glow)
};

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
  const zzzMat = new THREE.MeshStandardMaterial({
    color: 0x94A3B8,
    emissive: 0x64748B,
    emissiveIntensity: 0.25,
    roughness: 0.35,
    metalness: 0.05
  });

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
    new THREE.CapsuleGeometry(0.024, 0.12, 4, 8),
    inkMat
  );
  sleepyMouth.rotation.z = Math.PI / 2;
  sleepyMouth.position.set(0, -0.20, 0.67);
  sleepyMouth.visible = false;
  group.add(sleepyMouth);

  // Slow floating Zzz bubbles for lockout sleepy state
  const zzzGroup = new THREE.Group();
  const z1 = new THREE.Mesh(new THREE.SphereGeometry(0.048, 8, 8), zzzMat);
  z1.position.set(0.56, 0.44, 0.25);
  const z2 = new THREE.Mesh(new THREE.SphereGeometry(0.066, 8, 8), zzzMat);
  z2.position.set(0.70, 0.62, 0.20);
  const z3 = new THREE.Mesh(new THREE.SphereGeometry(0.085, 8, 8), zzzMat);
  z3.position.set(0.86, 0.82, 0.14);
  zzzGroup.add(z1, z2, z3);
  zzzGroup.visible = false;
  group.add(zzzGroup);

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
    zzzGroup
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
  const zzzMat = new THREE.MeshStandardMaterial({
    color: 0x94A3B8,
    emissive: 0x64748B,
    emissiveIntensity: 0.25,
    roughness: 0.35,
    metalness: 0.05
  });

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

  // Zzz bubbles when sleepy
  const zzzGroup = new THREE.Group();
  const z1 = new THREE.Mesh(new THREE.SphereGeometry(0.045, 8, 8), zzzMat);
  z1.position.set(0.48, 0.55, 0.25);
  const z2 = new THREE.Mesh(new THREE.SphereGeometry(0.062, 8, 8), zzzMat);
  z2.position.set(0.62, 0.72, 0.20);
  const z3 = new THREE.Mesh(new THREE.SphereGeometry(0.080, 8, 8), zzzMat);
  z3.position.set(0.78, 0.90, 0.14);
  zzzGroup.add(z1, z2, z3);
  zzzGroup.visible = false;
  group.add(zzzGroup);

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
    zzzGroup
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
  const zzzMat = new THREE.MeshStandardMaterial({ color: 0x94A3B8, emissive: 0x64748B, emissiveIntensity: 0.3, roughness: 0.35, metalness: 0.05 });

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
  const z1 = new THREE.Mesh(new THREE.SphereGeometry(0.045, 8, 8), zzzMat);
  z1.position.set(0.44, 0.52, 0.30);
  const z2 = new THREE.Mesh(new THREE.SphereGeometry(0.062, 8, 8), zzzMat);
  z2.position.set(0.58, 0.70, 0.25);
  const z3 = new THREE.Mesh(new THREE.SphereGeometry(0.080, 8, 8), zzzMat);
  z3.position.set(0.74, 0.90, 0.20);
  zzzGroup.add(z1, z2, z3);
  zzzGroup.visible = false;
  group.add(zzzGroup);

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
    tailGroup, sweatGroup, zzzGroup, halo, accentMat, shellMat,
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
  const tris = countTriangles(activeRig.group);
  notifyReady(tris);
}

function applyThemeColors() {
  if (!activeRig) return;
  if (activeRig.type === 'guardian') {
    activeRig.frameMat.color.setHex(isDarkTheme ? 0x263244 : 0x1E293B);
    activeRig.rimMat.color.setHex(isDarkTheme ? 0x60A5FA : 0x2563EB);
  } else if (activeRig.type === 'bin') {
    activeRig.bodyMat.color.setHex(isDarkTheme ? 0x2563EB : 0x2563EB);
    activeRig.bodyAccentMat.color.setHex(isDarkTheme ? 0x60A5FA : 0x3B82F6);
    activeRig.gunmetalMat.color.setHex(isDarkTheme ? 0x334155 : 0x1E293B);
    activeRig.recycleMat.color.setHex(isDarkTheme ? 0x4ADE80 : 0x2E7D5B);
  }
}

function applyRigFrame(t, dt, forceImmediate) {
  if (!activeRig || !rootGroup) return;
  const target = EMOTION_WEIGHTS[currentEmotion] || EMOTION_WEIGHTS.idle;
  const alpha = forceImmediate ? 1.0 : Math.min(1, dt / 0.25);

  blended.bobAmp += (target.bobAmp - blended.bobAmp) * alpha;
  blended.bobFreq += (target.bobFreq - blended.bobFreq) * alpha;
  blended.tilt += (target.tilt - blended.tilt) * alpha;
  blended.leanX += (target.leanX - blended.leanX) * alpha;
  blended.raise += (target.raise - blended.raise) * alpha;
  blended.spin += (target.spin - blended.spin) * alpha;
  blended.pulse += (target.pulse - blended.pulse) * alpha;
  blended.squint += (target.squint - blended.squint) * alpha;
  blended.browAngle += (target.browAngle - blended.browAngle) * alpha;
  blended.mouthOpen += (target.mouthOpen - blended.mouthOpen) * alpha;
  blended.mouthSmile += (target.mouthSmile - blended.mouthSmile) * alpha;
  blended.antennaWiggle += (target.antennaWiggle - blended.antennaWiggle) * alpha;
  blended.clawJitter += (target.clawJitter - blended.clawJitter) * alpha;
  blended.doorOpen += (target.doorOpen - blended.doorOpen) * alpha;
  blended.fill += (currentFillLevel - blended.fill) * alpha;
  blended.color.lerp(new THREE.Color(target.glow), alpha);

  // Random blinking
  let blinkFactor = 1.0;
  if (!forceImmediate) {
    if (t >= nextBlinkAt) {
      blinkProgress += dt * 7.5;
      if (blinkProgress >= Math.PI) {
        blinkProgress = 0;
        nextBlinkAt = t + 2.6 + ((t * 17) % 2.4);
      } else {
        blinkFactor = Math.max(0.08, 1.0 - Math.sin(blinkProgress));
      }
    }
  }

  const isSleepy = currentEmotion === 'sleepy';

  if (activeRig.type === 'smiley') {
    const isErrorShake = currentEmotion === 'error_shake';
    const isUnlocked = currentEmotion === 'unlocked';
    const shakeFactor = shakeTime > 0 ? (shakeTime / 0.70) : 0;
    const headShakeX = isErrorShake || shakeTime > 0
      ? Math.sin(t * 42) * 0.16 * Math.max(shakeFactor, isErrorShake ? 0.35 : 0)
      : 0;
    const headShakeYaw = shakeTime > 0 ? Math.sin(t * 42) * 0.24 * shakeFactor : 0;
    const unlockBounce = unlockBoostTime > 0 && !forceImmediate
      ? Math.abs(Math.sin(t * 8.5)) * 0.15 * Math.min(1, unlockBoostTime / 1.0)
      : 0;
    const bounceY = forceImmediate
      ? (isSleepy ? -0.06 : 0)
      : (isSleepy ? -0.06 + Math.sin(t * 0.8) * 0.01 : Math.sin(t * blended.bobFreq) * blended.bobAmp + unlockBounce + Math.sin(tapBoost * Math.PI) * 0.14);

    rootGroup.position.set(headShakeX, bounceY, 0);
    rootGroup.rotation.y = headShakeYaw + smoothPointerX * 0.32 + (forceImmediate || isSleepy ? 0 : Math.sin(t * 0.8) * 0.05);
    rootGroup.rotation.x = isSleepy ? 0.25 : (-smoothPointerY * 0.20 + blended.leanX * 0.65);
    rootGroup.rotation.z = blended.tilt * 0.6;

    // Dim slightly when sleepy
    activeRig.headMat.color.setHex(isSleepy ? 0xD4B352 : 0xFFD966);

    activeRig.openEyesGroup.visible = !isUnlocked && !isSleepy;
    activeRig.happyEyesGroup.visible = isUnlocked;
    activeRig.sleepyEyesGroup.visible = isSleepy;
    activeRig.zzzGroup.visible = isSleepy;

    if (activeRig.openEyesGroup.visible) {
      const eyeScaleY = Math.max(0.10, blinkFactor);
      activeRig.eyeL.scale.y = eyeScaleY;
      activeRig.eyeR.scale.y = eyeScaleY;
      const trackX = smoothPointerX * 0.045;
      const trackY = smoothPointerY * 0.036 + (currentEmotion === 'typing' ? -0.025 : 0);
      activeRig.eyeL.position.set(-0.24 + trackX, 0.14 + trackY, 0.64);
      activeRig.eyeR.position.set(0.24 + trackX, 0.14 + trackY, 0.64);
    }

    activeRig.browL.visible = isErrorShake;
    activeRig.browR.visible = isErrorShake;
    if (isErrorShake) {
      activeRig.browL.rotation.z = Math.PI / 2 - 0.30;
      activeRig.browR.rotation.z = Math.PI / 2 + 0.30;
    }

    activeRig.smileArc.visible = !isErrorShake && !isSleepy;
    activeRig.frownArc.visible = isErrorShake;
    activeRig.sleepyMouth.visible = isSleepy;
    if (activeRig.smileArc.visible) {
      const smileScale = isUnlocked ? 1.24 : 1.0;
      activeRig.smileArc.scale.set(smileScale, smileScale, 1.0);
    }

    if (activeRig.zzzGroup.visible && !forceImmediate) {
      activeRig.zzzGroup.position.y = (t * 0.18) % 0.18;
    }
    return;
  }

  if (activeRig.type === 'bin') {
    const isScanning = currentEmotion === 'curious_scanning';
    const isJoyful = currentEmotion === 'joyful';
    const isProud = currentEmotion === 'proud';
    const isWorried = currentEmotion === 'worried' || blended.fill >= 0.90;

    // Bin wobble & idle breathing
    const worriedWobble = isWorried && !forceImmediate && !isSleepy
      ? Math.sin(t * 14.0) * 0.08
      : 0;
    const scanShakeX = isScanning && !forceImmediate
      ? Math.sin(t * 24.0) * 0.055
      : 0;
    const bounceY = forceImmediate || isSleepy
      ? (isSleepy ? -0.05 : 0)
      : Math.sin(t * blended.bobFreq) * blended.bobAmp + Math.sin(tapBoost * Math.PI) * 0.14;

    rootGroup.position.set(scanShakeX, bounceY, 0);
    rootGroup.rotation.y = smoothPointerX * 0.36 + (forceImmediate || isSleepy ? 0 : Math.sin(t * 0.9) * 0.12);
    rootGroup.rotation.x = isSleepy ? 0.14 : (-smoothPointerY * 0.20 + blended.leanX * 0.55);
    rootGroup.rotation.z = blended.tilt * 0.5 + worriedWobble;

    // Color dimming on sleepy / crimson overflow highlight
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

    // Lid angle: opens for empty (<10%), proud, joyful flip, tap pop, or overflowing (>=90% rattle)
    const emptyBin = blended.fill < 0.10 || isProud;
    let lidAngle = 0;
    if (emptyBin) {
      lidAngle = -0.68;
    } else if (isScanning) {
      lidAngle = -0.28 - Math.abs(Math.sin(t * 6.0)) * 0.14;
    } else if (isWorried) {
      lidAngle = -0.32 - (forceImmediate ? 0 : Math.abs(Math.sin(t * 22.0)) * 0.24);
    }
    if (isJoyful && joyfulFlyTime > 0 && !forceImmediate) {
      const flipProgress = 1.0 - Math.min(1.0, joyfulFlyTime / 2.6);
      lidAngle = -1.15 - Math.sin(flipProgress * Math.PI * 3.0) * 0.35;
    } else if (tapBoost > 0.02 && !forceImmediate) {
      lidAngle = Math.min(lidAngle, -tapBoost * 0.85);
    }
    activeRig.lidPivot.rotation.x = lidAngle;

    // Papers driven by fill level & joyful fly-out animation
    const flyActive = isJoyful && joyfulFlyTime > 0 && !forceImmediate;
    const flyNorm = flyActive ? (1.0 - joyfulFlyTime / 2.6) : 0;
    const effectiveVisibleThreshold = isProud ? -1 : (isJoyful && !flyActive ? -1 : blended.fill);

    for (let i = 0; i < activeRig.papers.length; i++) {
      const p = activeRig.papers[i];
      if (flyActive) {
        const delayNorm = i * 0.055;
        const localT = Math.max(0, Math.min(1, (flyNorm - delayNorm) / 0.45));
        p.mesh.visible = localT < 0.98 && p.threshold <= Math.max(0.35, blended.fill + 0.15);
        if (p.mesh.visible) {
          p.mesh.position.set(
            p.basePos.x * (1 + localT * 1.8),
            p.basePos.y + localT * 1.45,
            p.basePos.z * (1 + localT * 1.4)
          );
          p.mesh.rotation.x += dt * 5.0;
          p.mesh.rotation.y += dt * 4.5;
          const s = Math.max(0.05, 1.0 - localT);
          p.mesh.scale.setScalar(s);
        }
      } else {
        const visible = effectiveVisibleThreshold >= p.threshold;
        p.mesh.visible = visible;
        if (visible) {
          p.mesh.scale.setScalar(1.0);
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
    if (activeRig.zzzGroup.visible && !forceImmediate) {
      activeRig.zzzGroup.position.y = (t * 0.18) % 0.18;
    }
    return;
  }

  // Legacy scenes ('clawy' / 'guardian') preserved for compatibility
  const shakeX = shakeTime > 0 ? Math.sin(t * 48) * 0.14 * (shakeTime / 0.45) : 0;
  const bounceY = forceImmediate ? 0 : Math.sin(t * blended.bobFreq) * blended.bobAmp + Math.sin(tapBoost * Math.PI) * 0.18;

  rootGroup.position.set(shakeX, bounceY, 0);
  rootGroup.rotation.y = smoothPointerX * 0.36 + (forceImmediate ? 0 : Math.sin(t * 0.9) * 0.09);
  rootGroup.rotation.x = -smoothPointerY * 0.22 + blended.leanX;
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

    const antOsc = forceImmediate ? 0 : Math.sin(t * 7.5) * blended.antennaWiggle;
    activeRig.antLGroup.rotation.z = antOsc;
    activeRig.antRGroup.rotation.z = -antOsc;

    const jitter = forceImmediate ? 0 : Math.sin(t * 36.0) * 0.12 * blended.clawJitter;
    const wave = forceImmediate ? 0 : Math.sin(t * 4.5) * (0.10 + tapBoost * 0.45 + Math.max(0, blended.raise) * 0.20);
    const proudBoost = currentEmotion === 'proud' ? 0.35 : 0;
    activeRig.clawL.rotation.z = -blended.raise * 0.50 - wave + jitter;
    activeRig.clawR.rotation.z = blended.raise * 0.50 + wave + proudBoost - jitter;
    activeRig.tailGroup.rotation.x = forceImmediate ? 0 : Math.sin(t * 2.4) * 0.12;
    activeRig.halo.rotation.z += dt * blended.spin;

    const showConfetti = currentEmotion === 'joyful' || currentEmotion === 'proud';
    activeRig.orb1.position.y = 0.46 + (forceImmediate ? 0 : Math.sin(t * 2.4) * 0.12);
    activeRig.orb2.position.y = 0.42 + (forceImmediate ? 0 : Math.cos(t * 2.6) * 0.12);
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
    if (activeRig.zzzGroup.visible && !forceImmediate) {
      activeRig.zzzGroup.position.y = (t * 0.18) % 0.18;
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
    activeRig.node1.position.y = 0.35 + (forceImmediate ? 0 : Math.sin(t * 2.3) * 0.10);
    const waveRot = (currentEmotion === 'inviting_wave' || tapBoost > 0.05) && !forceImmediate
      ? Math.sin(t * 5.2) * 0.35
      : 0;
    activeRig.waveArm.rotation.z = waveRot;
    activeRig.node2.position.y = -0.10 + (forceImmediate ? 0 : Math.cos(t * 2.3) * 0.10);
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

    lastFrameMs = performance.now();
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

  smoothPointerX += (pointerX - smoothPointerX) * Math.min(1, dt * 8);
  smoothPointerY += (pointerY - smoothPointerY) * Math.min(1, dt * 8);
  tapBoost = Math.max(0, tapBoost - dt * 2.8);
  if (shakeTime > 0) {
    shakeTime = Math.max(0, shakeTime - dt);
  }
  if (unlockBoostTime > 0) {
    unlockBoostTime = Math.max(0, unlockBoostTime - dt);
  }
  if (joyfulFlyTime > 0) {
    joyfulFlyTime = Math.max(0, joyfulFlyTime - dt);
  }

  const t = nowMs * 0.001;
  applyRigFrame(t, dt, false);
  renderer.render(scene, camera);
}

canvas.addEventListener('pointermove', (e) => {
  const rect = canvas.getBoundingClientRect();
  if (rect.width > 0 && rect.height > 0) {
    pointerX = ((e.clientX - rect.left) / rect.width) * 2 - 1;
    pointerY = -(((e.clientY - rect.top) / rect.height) * 2 - 1);
  }
});

canvas.addEventListener('pointerdown', (e) => {
  pointerDownPos = { x: e.clientX, y: e.clientY };
  const rect = canvas.getBoundingClientRect();
  if (rect.width > 0 && rect.height > 0) {
    pointerX = ((e.clientX - rect.left) / rect.width) * 2 - 1;
    pointerY = -(((e.clientY - rect.top) / rect.height) * 2 - 1);
  }
  tapBoost = 1.0;
});

canvas.addEventListener('pointerup', (e) => {
  if (pointerDownPos) {
    const dx = e.clientX - pointerDownPos.x;
    const dy = e.clientY - pointerDownPos.y;
    if (dx * dx + dy * dy <= 144) {
      tapBoost = 1.0;
      notifyTap();
    }
  }
  pointerDownPos = null;
});

canvas.addEventListener('pointerleave', () => {
  pointerX = 0;
  pointerY = 0;
  pointerDownPos = null;
});

window.addEventListener('resize', handleResize);
document.addEventListener('visibilitychange', () => {
  if (!document.hidden) {
    lastFrameMs = performance.now();
  }
});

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
    if (normalized === 'error_shake') {
      shakeTime = 0.70;
    } else if (normalized === 'unlocked') {
      unlockBoostTime = 2.5;
      tapBoost = 1.0;
    } else if (normalized === 'joyful') {
      if (changed) joyfulFlyTime = 2.6;
      tapBoost = 1.0;
    } else if (normalized === 'surprised') {
      tapBoost = 1.0;
    }
    if (isStaticMode && renderer && scene && camera) {
      applyRigFrame(0, 0.016, true);
      renderer.render(scene, camera);
    }
  },
  setFillLevel(fraction) {
    currentFillLevel = clampFill(Number(fraction));
    if (isStaticMode && renderer && scene && camera) {
      applyRigFrame(0, 0.016, true);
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
