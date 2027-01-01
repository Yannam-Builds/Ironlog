"""Reference Bayesian strength tracker, mirrored by StrengthTracker.kt.

State: level x = ln(true 1RM) and personal rate offset u (log gain per year).
Expected rate at any moment = population prior(lift, relative strength, experience) + u.
u decays toward 0 with time constant tau (a personal edge fades unless the data keep
showing it); x follows a random walk around that drift. Observations are log e1RM.
"""
import math

class Tracker:
    def __init__(self, level_walk_sd, offset_sd, tau_years, obs_sd):
        self.qx, self.su2, self.tau, self.r = level_walk_sd ** 2, offset_sd ** 2, tau_years, obs_sd ** 2
        self.x = None; self.u = 0.0; self.P = None; self.t = None

    def _transition(self, dt, rate):
        a = math.exp(-dt / self.tau) if self.tau > 0 else 0.0
        # Integral of the decaying offset over dt (contribution of u to the level).
        b = self.tau * (1 - a) if self.tau > 0 else 0.0
        q_u = self.su2 * (1 - a * a)
        return a, b, q_u

    def predict_state(self, dt, rate):
        a, b, q_u = self._transition(dt, rate)
        x = self.x + rate * dt + b * self.u; u = a * self.u
        p00, p01, p11 = self.P
        n00 = p00 + 2 * b * p01 + b * b * p11 + self.qx * dt + q_u * dt / 3.0
        n01 = a * (p01 + b * p11)
        n11 = a * a * p11 + q_u
        return x, u, (n00, n01, n11)

    def update(self, t, log_obs, rate):
        if self.x is None:
            self.x, self.t, self.P = log_obs, t, (self.r, 0.0, self.su2)
            return
        dt = max(0.0, t - self.t); self.t = t
        x, u, (n00, n01, n11) = self.predict_state(dt, rate)
        s = n00 + self.r; k0, k1 = n00 / s, n01 / s; y = log_obs - x
        self.x, self.u = x + k0 * y, u + k1 * y
        self.P = ((1 - k0) * n00, (1 - k0) * n01, n11 - k1 * n01)

    def predict(self, t, rate):
        x, u, P = self.predict_state(max(0.0, t - self.t), rate)
        return x, math.sqrt(P[0] + self.r)
