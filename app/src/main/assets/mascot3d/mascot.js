import * as THREE from './three.module.min.js';

const params = new URLSearchParams(window.location.search);
let currentSceneName = (params.get('scene') || 'clawy').toLowerCase();
let currentEmotion = (params.get('emotion') || 'idle').toLowerCase();
let isDarkTheme = params.get('dark') === '1';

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
let pointerX = 0;
let pointerY = 0;
let smoothPointerX = 0;
let smoothPointerY = 0;

const EMOTION_WEIGHTS = {
  idle:        { bobAmp: 0.06, bobFreq: 1.8, tilt: 0.03, raise: 0.0, spin: 0.25, pulse: 0.2, squint: 1.0, glow: 0xCC785C },
  scanning:    { bobAmp: 0.04, bobFreq: 3.2, tilt: 0.14, raise: 0.35, spin: 1.9, pulse: 0.85, squint: 0.85, glow: 0xCC785C },
  happy:       { bobAmp: 0.09, bobFreq: 2.6, tilt: -0.06, raise: 0.45, spin: 0.55, pulse: 0.6, squint: 1.08, glow: 0x2E7D5B },
  celebrating: { bobAmp: 0.13, bobFreq: 4.2, tilt: 0.10, raise: 0.85, spin: 1.4, pulse: 1.0, squint: 1.15, glow: 0x56C288 },
  worried:     { bobAmp: 0.025, bobFreq: 1.4, tilt: -0.14, raise: -0.25, spin: 0.15, pulse: 0.35, squint: 0.65, glow: 0xC62828 },
  typing:      { bobAmp: 0.03, bobFreq: 2.1, tilt: 0.16, raise: 0.15, spin: 0.4, pulse: 0.55, squint: 0.78, glow: 0xCC785C },
  error_shake: { bobAmp: 0.02, bobFreq: 2.0, tilt: -0.08, raise: -0.15, spin: 0.1, pulse: 0.95, squint: 0.55, glow: 0xC62828 },
  unlocked:    { bobAmp: 0.11, bobFreq: 3.4, tilt: 0.04, raise: 0.75, spin: 1.2, pulse: 1.0, squint: 1.12, glow: 0x56C288 },
  sleepy:      { bobAmp: 0.02, bobFreq: 0.9, tilt: 0.10, raise: -0.30, spin: 0.08, pulse: 0.15, squint: 0.28, glow: 0x8D887E }
};

let blended = {
  bobAmp: 0.06,
  bobFreq: 1.8,
  tilt: 0.03,
  raise: 0.0,
  spin: 0.25,
  pulse: 0.2,
  squint: 1.0,
  color: new THREE.Color(0xCC785C)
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

function buildClawyRig() {
  const group = new THREE.Group();
  const shellMat = new THREE.MeshStandardMaterial({
    color: 0xCC785C,
    roughness: 0.36,
    metalness: 0.08
  });
  const bellyMat = new THREE.MeshStandardMaterial({
    color: 0xF2D5C8,
    roughness: 0.45,
    metalness: 0.04
  });
  const darkEyeMat = new THREE.MeshStandardMaterial({
    color: 0x1C1B18,
    roughness: 0.2,
    metalness: 0.1
  });
  const eyeWhiteMat = new THREE.MeshStandardMaterial({
    color: 0xFAF9F5,
    roughness: 0.25,
    metalness: 0.02
  });
  const accentMat = new THREE.MeshStandardMaterial({
    color: 0x2E7D5B,
    emissive: 0x2E7D5B,
    emissiveIntensity: 0.35,
    roughness: 0.3,
    metalness: 0.15
  });

  // Main rounded body
  const body = new THREE.Mesh(new THREE.SphereGeometry(0.62, 20, 16), shellMat);
  body.scale.set(1.04, 1.12, 0.92);
  group.add(body);

  // Belly plate
  const belly = new THREE.Mesh(new THREE.SphereGeometry(0.46, 16, 12), bellyMat);
  belly.position.set(0, -0.08, 0.24);
  belly.scale.set(0.9, 0.95, 0.72);
  group.add(belly);

  // Tail fin segments
  const tailGroup = new THREE.Group();
  tailGroup.position.set(0, -0.64, -0.14);
  const seg1 = new THREE.Mesh(new THREE.CylinderGeometry(0.32, 0.24, 0.24, 14), shellMat);
  tailGroup.add(seg1);
  const finL = new THREE.Mesh(new THREE.BoxGeometry(0.32, 0.08, 0.24), shellMat);
  finL.position.set(-0.20, -0.14, -0.02);
  finL.rotation.z = 0.25;
  tailGroup.add(finL);
  const finR = new THREE.Mesh(new THREE.BoxGeometry(0.32, 0.08, 0.24), shellMat);
  finR.position.set(0.20, -0.14, -0.02);
  finR.rotation.z = -0.25;
  tailGroup.add(finR);
  group.add(tailGroup);

  // Eyes + tracking pupils
  const eyeL = new THREE.Group();
  eyeL.position.set(-0.22, 0.30, 0.50);
  const scleraL = new THREE.Mesh(new THREE.SphereGeometry(0.14, 14, 12), eyeWhiteMat);
  const pupilL = new THREE.Mesh(new THREE.SphereGeometry(0.075, 12, 10), darkEyeMat);
  pupilL.position.set(0, 0, 0.095);
  eyeL.add(scleraL, pupilL);

  const eyeR = new THREE.Group();
  eyeR.position.set(0.22, 0.30, 0.50);
  const scleraR = new THREE.Mesh(new THREE.SphereGeometry(0.14, 14, 12), eyeWhiteMat);
  const pupilR = new THREE.Mesh(new THREE.SphereGeometry(0.075, 12, 10), darkEyeMat);
  pupilR.position.set(0, 0, 0.095);
  eyeR.add(scleraR, pupilR);
  group.add(eyeL, eyeR);

  // Antennae
  const antL = new THREE.Mesh(new THREE.CylinderGeometry(0.022, 0.032, 0.45, 8), shellMat);
  antL.position.set(-0.24, 0.78, 0.14);
  antL.rotation.z = 0.32;
  const antR = new THREE.Mesh(new THREE.CylinderGeometry(0.022, 0.032, 0.45, 8), shellMat);
  antR.position.set(0.24, 0.78, 0.14);
  antR.rotation.z = -0.32;
  group.add(antL, antR);

  // Claws (left & right articulated arms)
  const clawL = new THREE.Group();
  clawL.position.set(-0.68, 0.06, 0.18);
  const armL = new THREE.Mesh(new THREE.CylinderGeometry(0.075, 0.085, 0.36, 10), shellMat);
  armL.rotation.z = 0.9;
  const pincerLA = new THREE.Mesh(new THREE.SphereGeometry(0.20, 12, 10), shellMat);
  pincerLA.position.set(-0.24, 0.18, 0.10);
  pincerLA.scale.set(1.15, 0.75, 0.85);
  const pincerLB = new THREE.Mesh(new THREE.SphereGeometry(0.16, 12, 10), shellMat);
  pincerLB.position.set(-0.22, 0.03, 0.10);
  pincerLB.scale.set(1.05, 0.55, 0.80);
  clawL.add(armL, pincerLA, pincerLB);

  const clawR = new THREE.Group();
  clawR.position.set(0.68, 0.06, 0.18);
  const armR = new THREE.Mesh(new THREE.CylinderGeometry(0.075, 0.085, 0.36, 10), shellMat);
  armR.rotation.z = -0.9;
  const pincerRA = new THREE.Mesh(new THREE.SphereGeometry(0.20, 12, 10), shellMat);
  pincerRA.position.set(0.24, 0.18, 0.10);
  pincerRA.scale.set(1.15, 0.75, 0.85);
  const pincerRB = new THREE.Mesh(new THREE.SphereGeometry(0.16, 12, 10), shellMat);
  pincerRB.position.set(0.22, 0.03, 0.10);
  pincerRB.scale.set(1.05, 0.55, 0.80);
  clawR.add(armR, pincerRA, pincerRB);
  group.add(clawL, clawR);

  // Orbiting status ring / sparkle nodes
  const halo = new THREE.Mesh(new THREE.TorusGeometry(0.92, 0.032, 8, 36), accentMat);
  halo.rotation.x = Math.PI * 0.42;
  halo.position.y = -0.05;
  group.add(halo);

  const orbGeo = new THREE.OctahedronGeometry(0.085, 0);
  const orb1 = new THREE.Mesh(orbGeo, accentMat);
  orb1.position.set(-0.86, 0.52, 0.20);
  const orb2 = new THREE.Mesh(orbGeo, accentMat);
  orb2.position.set(0.86, 0.48, -0.15);
  group.add(orb1, orb2);

  return {
    type: 'clawy',
    group,
    eyeL,
    eyeR,
    pupilL,
    pupilR,
    clawL,
    clawR,
    tailGroup,
    halo,
    accentMat,
    shellMat,
    orb1,
    orb2
  };
}

function buildGuardianRig() {
  const group = new THREE.Group();
  const frameMat = new THREE.MeshStandardMaterial({
    color: 0x252320,
    roughness: 0.32,
    metalness: 0.45
  });
  const rimMat = new THREE.MeshStandardMaterial({
    color: 0xCC785C,
    roughness: 0.32,
    metalness: 0.25
  });
  const visorMat = new THREE.MeshStandardMaterial({
    color: 0x141413,
    roughness: 0.18,
    metalness: 0.2
  });
  const coreMat = new THREE.MeshStandardMaterial({
    color: 0x56C288,
    emissive: 0x2E7D5B,
    emissiveIntensity: 0.65,
    roughness: 0.2,
    metalness: 0.18
  });

  // Chamfered shield silhouette
  const shieldShape = new THREE.Shape();
  shieldShape.moveTo(0, 0.86);
  shieldShape.lineTo(0.68, 0.56);
  shieldShape.lineTo(0.62, -0.14);
  shieldShape.quadraticCurveTo(0.46, -0.68, 0, -0.92);
  shieldShape.quadraticCurveTo(-0.46, -0.68, -0.62, -0.14);
  shieldShape.lineTo(-0.68, 0.56);
  shieldShape.closePath();

  const extrudeGeo = new THREE.ExtrudeGeometry(shieldShape, {
    depth: 0.24,
    bevelEnabled: true,
    bevelSegments: 2,
    steps: 1,
    bevelSize: 0.06,
    bevelThickness: 0.06
  });
  extrudeGeo.center();
  const shieldBody = new THREE.Mesh(extrudeGeo, frameMat);
  group.add(shieldBody);

  // Inner metallic bezel ring
  const ring = new THREE.Mesh(new THREE.TorusGeometry(0.46, 0.045, 10, 32), rimMat);
  ring.position.set(0, 0.04, 0.17);
  group.add(ring);

  // Dark visor window
  const visor = new THREE.Mesh(new THREE.CylinderGeometry(0.38, 0.38, 0.08, 24), visorMat);
  visor.rotation.x = Math.PI / 2;
  visor.position.set(0, 0.04, 0.15);
  group.add(visor);

  // Glowing lock-eye / crystal pupils
  const eyeGroup = new THREE.Group();
  eyeGroup.position.set(0, 0.06, 0.21);
  const eyeL = new THREE.Mesh(new THREE.SphereGeometry(0.085, 12, 10), coreMat);
  eyeL.position.set(-0.14, 0.03, 0);
  const eyeR = new THREE.Mesh(new THREE.SphereGeometry(0.085, 12, 10), coreMat);
  eyeR.position.set(0.14, 0.03, 0);
  const coreDiamond = new THREE.Mesh(new THREE.OctahedronGeometry(0.11, 0), coreMat);
  coreDiamond.position.set(0, -0.14, 0.01);
  eyeGroup.add(eyeL, eyeR, coreDiamond);
  group.add(eyeGroup);

  // Protective orbital shield ring + nodes
  const orbitRing = new THREE.Mesh(new THREE.TorusGeometry(0.95, 0.028, 8, 36), coreMat);
  orbitRing.rotation.x = Math.PI * 0.38;
  group.add(orbitRing);

  const nodeGeo = new THREE.OctahedronGeometry(0.08, 0);
  const node1 = new THREE.Mesh(nodeGeo, rimMat);
  node1.position.set(-0.90, 0.35, 0.12);
  const node2 = new THREE.Mesh(nodeGeo, rimMat);
  node2.position.set(0.90, -0.25, 0.12);
  group.add(node1, node2);

  return {
    type: 'guardian',
    group,
    eyeGroup,
    eyeL,
    eyeR,
    coreDiamond,
    orbitRing,
    node1,
    node2,
    coreMat,
    frameMat,
    rimMat
  };
}

function rebuildSceneRig() {
  if (!rootGroup) return;
  if (activeRig) {
    rootGroup.remove(activeRig.group);
    disposeObject3D(activeRig.group);
    activeRig = null;
  }
  activeRig = currentSceneName === 'guardian' ? buildGuardianRig() : buildClawyRig();
  applyThemeColors();
  rootGroup.add(activeRig.group);
  const tris = countTriangles(activeRig.group);
  notifyReady(tris);
}

function applyThemeColors() {
  if (!activeRig) return;
  if (activeRig.type === 'guardian') {
    activeRig.frameMat.color.setHex(isDarkTheme ? 0x2F2C27 : 0x24221F);
  }
}

function initWebGL() {
  try {
    renderer = new THREE.WebGLRenderer({
      canvas,
      alpha: true,
      antialias: true,
      powerPreference: 'low-power'
    });
    renderer.shadowMap.enabled = false;
    renderer.setClearColor(0x000000, 0);
    const dpr = Math.min(window.devicePixelRatio || 1, 1.5);
    renderer.setPixelRatio(dpr);

    scene = new THREE.Scene();
    camera = new THREE.PerspectiveCamera(34, 1, 0.1, 20);
    camera.position.set(0, 0.08, 4.1);

    const hemi = new THREE.HemisphereLight(0xFFFDF8, 0x3A3530, 1.15);
    scene.add(hemi);
    const key = new THREE.DirectionalLight(0xFFF6EC, 1.35);
    key.position.set(2.2, 3.1, 3.6);
    scene.add(key);
    const rim = new THREE.DirectionalLight(0xCC785C, 0.55);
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
    animate(lastFrameMs);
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
  if (isPaused || document.hidden) return;

  // 30 FPS cap
  const elapsed = nowMs - lastFrameMs;
  if (elapsed < 33.3) return;
  const dt = Math.min(elapsed / 1000, 0.08);
  lastFrameMs = nowMs;

  const target = EMOTION_WEIGHTS[currentEmotion] || EMOTION_WEIGHTS.idle;
  // ~250ms smooth lerp
  const alpha = Math.min(1, dt / 0.25);
  blended.bobAmp += (target.bobAmp - blended.bobAmp) * alpha;
  blended.bobFreq += (target.bobFreq - blended.bobFreq) * alpha;
  blended.tilt += (target.tilt - blended.tilt) * alpha;
  blended.raise += (target.raise - blended.raise) * alpha;
  blended.spin += (target.spin - blended.spin) * alpha;
  blended.pulse += (target.pulse - blended.pulse) * alpha;
  blended.squint += (target.squint - blended.squint) * alpha;
  blended.color.lerp(new THREE.Color(target.glow), alpha);

  smoothPointerX += (pointerX - smoothPointerX) * Math.min(1, dt * 8);
  smoothPointerY += (pointerY - smoothPointerY) * Math.min(1, dt * 8);
  tapBoost = Math.max(0, tapBoost - dt * 2.8);
  if (shakeTime > 0) {
    shakeTime = Math.max(0, shakeTime - dt);
  }

  const t = nowMs * 0.001;
  if (activeRig && rootGroup) {
    const shakeX = shakeTime > 0 ? Math.sin(t * 48) * 0.14 * (shakeTime / 0.45) : 0;
    const bounceY = Math.sin(t * blended.bobFreq) * blended.bobAmp + Math.sin(tapBoost * Math.PI) * 0.18;

    rootGroup.position.set(shakeX, bounceY, 0);
    rootGroup.rotation.y = smoothPointerX * 0.38 + Math.sin(t * 0.9) * 0.10;
    rootGroup.rotation.x = -smoothPointerY * 0.22 + (currentEmotion === 'sleepy' ? 0.15 : 0);
    rootGroup.rotation.z = blended.tilt;

    if (activeRig.type === 'clawy') {
      activeRig.eyeL.scale.y = blended.squint;
      activeRig.eyeR.scale.y = blended.squint;
      activeRig.pupilL.position.x = smoothPointerX * 0.04;
      activeRig.pupilL.position.y = smoothPointerY * 0.035;
      activeRig.pupilR.position.x = smoothPointerX * 0.04;
      activeRig.pupilR.position.y = smoothPointerY * 0.035;

      const wave = Math.sin(t * 4.5) * (0.12 + tapBoost * 0.45 + blended.raise * 0.22);
      activeRig.clawL.rotation.z = -blended.raise * 0.55 - wave;
      activeRig.clawR.rotation.z = blended.raise * 0.55 + wave;
      activeRig.tailGroup.rotation.x = Math.sin(t * 2.4) * 0.12;
      activeRig.halo.rotation.z += dt * blended.spin;
      activeRig.orb1.position.y = 0.46 + Math.sin(t * 2.2) * 0.12;
      activeRig.orb2.position.y = 0.42 + Math.cos(t * 2.4) * 0.12;
      activeRig.accentMat.color.copy(blended.color);
      activeRig.accentMat.emissive.copy(blended.color);
      activeRig.accentMat.emissiveIntensity = 0.25 + blended.pulse * 0.65;
    } else {
      activeRig.eyeL.scale.y = blended.squint;
      activeRig.eyeR.scale.y = blended.squint;
      activeRig.eyeGroup.position.x = smoothPointerX * 0.045;
      activeRig.eyeGroup.position.y = 0.06 + smoothPointerY * 0.04;
      activeRig.coreDiamond.rotation.y += dt * (1.2 + blended.spin);
      activeRig.orbitRing.rotation.z += dt * blended.spin;
      activeRig.node1.position.y = 0.35 + Math.sin(t * 2.3) * 0.10;
      activeRig.node2.position.y = -0.25 + Math.cos(t * 2.3) * 0.10;
      activeRig.coreMat.color.copy(blended.color);
      activeRig.coreMat.emissive.copy(blended.color);
      activeRig.coreMat.emissiveIntensity = 0.35 + blended.pulse * 0.75;
    }
  }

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
  const rect = canvas.getBoundingClientRect();
  if (rect.width > 0 && rect.height > 0) {
    pointerX = ((e.clientX - rect.left) / rect.width) * 2 - 1;
    pointerY = -(((e.clientY - rect.top) / rect.height) * 2 - 1);
  }
  tapBoost = 1.0;
});

canvas.addEventListener('pointerleave', () => {
  pointerX = 0;
  pointerY = 0;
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
    }
  },
  setEmotion(nextEmotion) {
    const normalized = String(nextEmotion || 'idle').toLowerCase();
    currentEmotion = normalized;
    if (normalized === 'error_shake') {
      shakeTime = 0.45;
    } else if (normalized === 'celebrating' || normalized === 'unlocked') {
      tapBoost = 1.0;
    }
  },
  setDarkTheme(dark) {
    isDarkTheme = Boolean(dark);
    applyThemeColors();
  },
  triggerTap() {
    tapBoost = 1.0;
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
