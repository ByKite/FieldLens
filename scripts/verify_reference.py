"""Compare RfReference CSV on stdin with an independent separable array solution."""
import csv
import math
import sys
import warnings

import numpy as np
from scipy.optimize import brentq, minimize, minimize_scalar
from scipy.signal.windows import chebwin
from scipy.special import roots_legendre

y, quadrature = roots_legendre(160)
y = (y[:, None] + 1) / 2
az = np.arange(720) * np.pi / 360
x, z = np.sqrt(1-y*y)*np.cos(az), np.sqrt(1-y*y)*np.sin(az)
weights = quadrature[:,None] / 2 * (y**1.7 + (.08*y)**2)
windows = {}
for n in [4, 8]:
    with warnings.catch_warnings():
        warnings.simplefilter("ignore", UserWarning)  # deliberate low-attenuation window
        windows[n] = dict(UNIFORM=np.ones(n), CHEBYSHEV=chebwin(n, 25), HAMMING=np.hamming(n),
                          BINOMIAL=np.array([math.comb(n-1,i) for i in range(n)]))


def check(row):
    n = int(row["n"])
    s, theta, phi = map(float, (row["spacing"], row["theta"], row["phi"]))
    phi = math.radians(phi)
    u, v = np.sin(math.radians(theta))*np.array([math.cos(phi),math.sin(phi)])
    target = np.array([u, math.cos(math.radians(theta)), v])
    w = windows[n][row["window"]][:n//2][::-1]
    w = w / w.sum()

    def axis(delta):
        return sum(a*np.cos((2*i+1)*np.pi*s*delta) for i,a in enumerate(w))

    def field(a, b):
        return abs(axis(a-u)*axis(b-v)) * np.maximum(0., 1-a*a-b*b)**.425

    af = axis(x-u)*axis(z-v)
    power = np.sum(weights*af**2) * 2*np.pi / az.size
    grid = abs(af)*y**.85
    best = np.unravel_index(np.argmax(grid), grid.shape)

    def optimize(point):
        opt = minimize(lambda q: -field(*q), point, method="Nelder-Mead",
                       options={"xatol":1e-10,"fatol":1e-11})
        assert opt.success
        a,b = opt.x
        return np.array([a, math.sqrt(1-a*a-b*b), b]), -opt.fun

    peak, amplitude = optimize([x[best], z[best]])
    d0 = 10*np.log10(4*np.pi*amplitude**2/power)
    probe_error = outside_error = 0
    if int(row["lesson"]):
        peak, amplitude = optimize([u,v])
        region = np.where(x*u+y*target[1]+z*v <= np.sqrt(.5), grid, 0.)
        ij = np.unravel_index(region.argmax(), region.shape)
        direction, level = optimize([x[ij],z[ij]])
        e = np.array([target[1]*math.cos(phi), -math.sin(math.radians(theta)), target[1]*math.sin(phi)])
        h = np.array([-math.sin(phi), 0., math.cos(phi)])

        def edge(a):
            point = (target+np.cos(a)*e+np.sin(a)*h)/np.sqrt(2.)
            return field(point[...,0],point[...,2])

        b = az[np.argmax(edge(az[:,None]))]
        boundary = -minimize_scalar(lambda a:-edge(a),bounds=(b-.02,b+.02),method="bounded").fun
        outside = max(boundary,level if direction@target <= np.sqrt(.5) else 0.)
        probe = field(u-1/.90,v)
        for name, value in [("probe",probe), ("outside",outside)]:
            expected = 20*np.log10(max(1e-12,value/field(u,v)))
            observed = float(row[name])
            error = abs(max(-60.,observed)-max(-60.,expected))
            if name == "probe":
                probe_error = error
            else:
                outside_error = error

    measured = np.array([float(row[k]) for k in "xyz"])
    angle = math.degrees(math.acos(np.clip(peak@measured/np.linalg.norm(measured),-1,1)))
    tangent = np.cross([-math.sin(phi),0.,math.cos(phi)],peak)
    tangent /= np.linalg.norm(tangent)

    def half(ang):
        a,b,c = math.cos(ang)*peak+math.sin(ang)*tangent
        return field(a,c)-amplitude/np.sqrt(2) if b>=0 else -amplitude/np.sqrt(2)

    width = 0.
    for sign in (-1,1):
        stop = next(i for i in range(1,181) if half(sign*math.radians(i)) < 0)
        width += math.degrees(brentq(lambda a:half(sign*a),0.,math.radians(stop)))
    return np.array([angle, abs(d0-float(row["d0"])), abs(width-float(row["width"])),probe_error,outside_error])


rows = list(csv.DictReader(sys.stdin))
assert len(rows) == 157
errors = np.stack([check(row) for row in rows])
print("Absolute error: peak_deg, D0_dB, width_deg, probe_dB, outside_dB")
limits = np.array([.5,.2,.5,.2,.2])
for title,first,last in [("matrix",0,72),("lesson",72,154),("original",154,157)]:
    group = errors[first:last]
    assert np.isfinite(group).all()
    print(title,last-first, "max", group.max(axis=0).round(6), "failed",np.sum((group>limits).any(axis=1)))
    for col in [0,1,2,3,4]:
        i = first+group[:,col].argmax()
        if errors[i,col] > 0:
            print(col, *list(rows[i].values())[:5], round(errors[i,col],6))
assert (errors <= limits).all()
