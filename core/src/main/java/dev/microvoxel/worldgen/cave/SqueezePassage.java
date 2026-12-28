package dev.microvoxel.worldgen.cave;

import static dev.microvoxel.worldgen.cave.SubmergedPassage.facet;
import static dev.microvoxel.worldgen.cave.SubmergedPassage.mix;
import static dev.microvoxel.worldgen.cave.SubmergedPassage.unit;

import java.util.ArrayList;
import java.util.List;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.worldgen.NativeWorldgen;
import dev.microvoxel.worldgen.cave.SubmergedPassage.Point;
import dev.microvoxel.worldgen.cliff.CliffRelief;

/**
 * A dry passage that winds from the surface down into a cave, as a hydrothermal cave does: round tubes, tall slots,
 * low crawls, squeezes only a body lying down gets through, and small rooms between them. Its floor only descends,
 * never steeper than one can crawl back up, and a crawling body fits all the way along it.
 */
public final class SqueezePassage {
	/** Half of a crawling body at its widest, lying flat and facing diagonally, and its height pitched on a slope. */
	static final double BODY = .425, BODY_HEIGHT = .69;
	/** Room kept beside the body, so that every quarter cell it is in is opened whole, as {@link SubmergedPassage#CLEARANCE}. */
	static final double CLEARANCE = .1875 + .0125;
	/** Room kept over the floor: the body, a floor block a cut only grazed and so left whole, and a quarter cell over it opened whole. */
	static final double HEADROOM = BODY_HEIGHT + .1875 + .1875 + .0625;
	/** Steepest floor, a little over 40 degrees, the steepest a crawler leans. */
	static final double MAX_GRADIENT = .9;
	static final double STEP = .5;

	/** Where the floor is, which way is across it, and how wide (from the middle) and high the passage is there. */
	public record Section(Point floor, Point right, double width, double height, double along) { }
	public record Plan(Point entrance, Point cave, List<Section> sections, long salt) {
		public Plan { sections = List.copyOf(sections); }
		public double minX() { return Prepared.of(this).minX; }
		public double maxX() { return Prepared.of(this).maxX; }
		public double minY() { return Prepared.of(this).minY; }
		public double maxY() { return Prepared.of(this).maxY; }
		public double minZ() { return Prepared.of(this).minZ; }
		public double maxZ() { return Prepared.of(this).maxZ; }
		public double length() { return sections.get(sections.size() - 1).along; }
		public boolean intersects(int x, int z) {
			Prepared p = Prepared.of(this);
			return p.maxX > x && p.minX < x + 16 && p.maxZ > z && p.minZ < z + 16;
		}
		public boolean opens(double x, double y, double z) {
			for (Seg seg : Prepared.of(this).segments) {
				if (seg.opens(x, y, z, salt)) return true;
			}
			return false;
		}
		/** The eighth cells of a block that the passage opens, as the layers of {@link TerrainFine}; null if none. */
		public long[] fine(int x,int y,int z) {
			if (NativeWorldgen.available()) {
				PreparedState state = PREPARED.get();
				Prepared prep = state.get(this);
				if (prep.segments.length == 0) return null;
				if (NativeWorldgen.squeezeFine(prep.segData, prep.segments.length, salt, x, y, z, state.outLayers)) {
					return state.outLayers.clone();
				}
				return null;
			}
			return fineJava(x, y, z);
		}

		/**
		 * Chunk-batched fine evaluation: evaluates {@code blockCount} candidate blocks ({@code coordsXYZ[3*b..3*b+2]})
		 * in a single native JNI call with one-time segment transfer and batch AABB culling.
		 */
		public int fineBatch(int[] coordsXYZ, int blockCount, long[] outLayers, int[] outIndices) {
			if (blockCount <= 0) return 0;
			PreparedState state = PREPARED.get();
			Prepared prep = state.get(this);
			if (prep.segments.length == 0) return 0;
			if (NativeWorldgen.available()) {
				return NativeWorldgen.squeezeFineBatch(prep.segData, prep.segments.length, salt,
						coordsXYZ, blockCount, outLayers, outIndices);
			}
			int hits = 0;
			for (int b = 0; b < blockCount; b++) {
				long[] layers = fineJava(coordsXYZ[b * 3], coordsXYZ[b * 3 + 1], coordsXYZ[b * 3 + 2]);
				if (layers != null) {
					outIndices[hits] = b;
					System.arraycopy(layers, 0, outLayers, hits * TerrainFine.SIZE, TerrainFine.SIZE);
					hits++;
				}
			}
			return hits;
		}

		public long[] fineJava(int x, int y, int z) {
			// Only segments that reach a cell can open any of it: first those of the block, then those of each quarter.
			PreparedState state = PREPARED.get();
			Prepared prep = state.get(this);
			Seg[] segments = prep.segments;
			state.ensureCapacity(segments.length);
			Seg[] near = state.near, close = state.close;
			int count = nearAll(segments, x + .5, y + .5, z + .5, BLOCK_RADIUS, near);
			if(count==0)return null;
			int size=TerrainFine.SIZE;
			long[] layers=null;
			Seg last = null;
			for(int qy=0;qy<4;qy++)for(int qz=0;qz<4;qz++)for(int qx=0;qx<4;qx++) {
				int n = nearFiltered(near, count, x + (qx + .5) / 4, y + (qy + .5) / 4, z + (qz + .5) / 4, QUARTER_RADIUS, close);
				if(n==0)continue;
				for(int e=0;e<8;e++) {
					int ex=qx*2+(e&1),ey=qy*2+(e>>1&1),ez=qz*2+(e>>2);
					double px = x+(ex+.5)/size, py = y+(ey+.5)/size, pz = z+(ez+.5)/size;
					boolean open = last != null && last.opens(px, py, pz, salt);
					for(int k=0;k<n && !open;k++) {
						Seg g = close[k];
						if (g != last && g.opens(px, py, pz, salt)) {
							open = true;
							last = g;
						}
					}
					if (open) {
						if(layers==null)layers=new long[size];
						layers[ey]|=1L<<TerrainFine.index(ex,ez);
					}
				}
			}
			return layers;
		}
	}
	private static final double BLOCK_RADIUS = Math.sqrt(3) / 2;
	private static final double QUARTER_RADIUS = Math.sqrt(3) / 8;
	private static final ThreadLocal<PreparedState> PREPARED = ThreadLocal.withInitial(PreparedState::new);
	private static final class PreparedState {
		final Prepared[] ring = new Prepared[4];
		Seg[] near = new Seg[32];
		Seg[] close = new Seg[32];
		final long[] outLayers = new long[TerrainFine.SIZE];
		Prepared get(Plan plan) {
			for (int i = 0; i < ring.length; i++) {
				if (ring[i] != null && ring[i].plan == plan) {
					if (i > 0) {
						Prepared hit = ring[i];
						System.arraycopy(ring, 0, ring, 1, i);
						ring[0] = hit;
					}
					return ring[0];
				}
			}
			Prepared created = new Prepared(plan);
			System.arraycopy(ring, 0, ring, 1, ring.length - 1);
			ring[0] = created;
			return created;
		}
		void ensureCapacity(int n) {
			if (near.length < n) {
				near = new Seg[n];
				close = new Seg[n];
			}
		}
	}
	private static final class Prepared {
		final Plan plan;
		final double minX, maxX, minY, maxY, minZ, maxZ;
		final Seg[] segments;
		final double[] segData;
		Prepared(Plan plan) {
			this.plan = plan;
			double mnX = Double.POSITIVE_INFINITY, mxX = Double.NEGATIVE_INFINITY;
			double mnY = Double.POSITIVE_INFINITY, mxY = Double.NEGATIVE_INFINITY;
			double mnZ = Double.POSITIVE_INFINITY, mxZ = Double.NEGATIVE_INFINITY;
			for (Section s : plan.sections) {
				double sx = side(s);
				mnX = Math.min(mnX, s.floor.x() - sx - .4);
				mxX = Math.max(mxX, s.floor.x() + sx + .4);
				mnY = Math.min(mnY, s.floor.y() - .4);
				mxY = Math.max(mxY, s.floor.y() + top(s) + .4);
				mnZ = Math.min(mnZ, s.floor.z() - sx - .4);
				mxZ = Math.max(mxZ, s.floor.z() + sx + .4);
			}
			this.minX = mnX; this.maxX = mxX;
			this.minY = mnY; this.maxY = mxY;
			this.minZ = mnZ; this.maxZ = mxZ;
			int count = Math.max(0, plan.sections.size() - 1);
			this.segments = new Seg[count];
			this.segData = new double[count * NativeWorldgen.SQUEEZE_STRIDE];
			for (int i = 0; i < count; i++) {
				Seg seg = new Seg(plan.sections.get(i), plan.sections.get(i + 1));
				this.segments[i] = seg;
				int base = i * NativeWorldgen.SQUEEZE_STRIDE;
				segData[base] = seg.afx; segData[base + 1] = seg.afy; segData[base + 2] = seg.afz;
				segData[base + 3] = seg.lx; segData[base + 4] = seg.ly; segData[base + 5] = seg.lz;
				segData[base + 6] = seg.lxz2; segData[base + 7] = seg.l3d2;
				segData[base + 8] = seg.minX; segData[base + 9] = seg.minY; segData[base + 10] = seg.minZ;
				segData[base + 11] = seg.maxX; segData[base + 12] = seg.maxY; segData[base + 13] = seg.maxZ;
				segData[base + 14] = seg.reach;
				segData[base + 15] = seg.arx; segData[base + 16] = seg.ary; segData[base + 17] = seg.arz;
				segData[base + 18] = seg.brx; segData[base + 19] = seg.bry; segData[base + 20] = seg.brz;
				segData[base + 21] = seg.aAlong; segData[base + 22] = seg.bAlong;
				segData[base + 23] = seg.aWidth; segData[base + 24] = seg.bWidth;
				segData[base + 25] = seg.aHeight; segData[base + 26] = seg.bHeight;
			}
		}
		static Prepared of(Plan plan) { return PREPARED.get().get(plan); }
	}
	private static int nearAll(Seg[] segments, double cx, double cy, double cz, double radius, Seg[] into) {
		int n = 0;
		for (Seg g : segments) {
			double r = g.reach + radius;
			if (cx < g.minX - r || cx > g.maxX + r
					|| cy < g.minY - r || cy > g.maxY + r
					|| cz < g.minZ - r || cz > g.maxZ + r) continue;
			double dx = cx - g.afx, dy = cy - g.afy, dz = cz - g.afz;
			double t = dev.microvoxel.MathCompat.clamp((dx * g.lx + dy * g.ly + dz * g.lz) / g.l3d2, 0, 1);
			double px = dx - g.lx * t, py = dy - g.ly * t, pz = dz - g.lz * t;
			if (px * px + py * py + pz * pz <= r * r) into[n++] = g;
		}
		return n;
	}
	private static int nearFiltered(Seg[] from, int count, double cx, double cy, double cz, double radius, Seg[] into) {
		int n = 0;
		for (int k = 0; k < count; k++) {
			Seg g = from[k];
			double r = g.reach + radius;
			if (cx < g.minX - r || cx > g.maxX + r
					|| cy < g.minY - r || cy > g.maxY + r
					|| cz < g.minZ - r || cz > g.maxZ + r) continue;
			double dx = cx - g.afx, dy = cy - g.afy, dz = cz - g.afz;
			double t = dev.microvoxel.MathCompat.clamp((dx * g.lx + dy * g.ly + dz * g.lz) / g.l3d2, 0, 1);
			double px = dx - g.lx * t, py = dy - g.ly * t, pz = dz - g.lz * t;
			if (px * px + py * py + pz * pz <= r * r) into[n++] = g;
		}
		return n;
	}
	private static final class Seg {
		final double afx, afy, afz, lx, ly, lz, lxz2, l3d2;
		final double minX, maxX, minY, maxY, minZ, maxZ, reach;
		final double arx, ary, arz, brx, bry, brz;
		final double aAlong, bAlong, aWidth, bWidth, aHeight, bHeight;
		Seg(Section a, Section b) {
			afx = a.floor.x(); afy = a.floor.y(); afz = a.floor.z();
			double bfx = b.floor.x(), bfy = b.floor.y(), bfz = b.floor.z();
			lx = bfx - afx; ly = bfy - afy; lz = bfz - afz;
			lxz2 = lx * lx + lz * lz;
			l3d2 = lxz2 + ly * ly;
			minX = Math.min(afx, bfx); maxX = Math.max(afx, bfx);
			minY = Math.min(afy, bfy); maxY = Math.max(afy, bfy);
			minZ = Math.min(afz, bfz); maxZ = Math.max(afz, bfz);
			reach = reach(a, b);
			arx = a.right.x(); ary = a.right.y(); arz = a.right.z();
			brx = b.right.x(); bry = b.right.y(); brz = b.right.z();
			aAlong = a.along; bAlong = b.along;
			aWidth = a.width; bWidth = b.width;
			aHeight = a.height; bHeight = b.height;
		}
		boolean opens(double px, double py, double pz, long salt) {
			if (px < minX - reach || px > maxX + reach
					|| py < minY - reach || py > maxY + reach
					|| pz < minZ - reach || pz > maxZ + reach) return false;
			double side = BODY + CLEARANCE;
			double halfHeadroom = HEADROOM / 2;
			if (SubmergedPassage.core(px - afx, py - afy - halfHeadroom, pz - afz, lx, ly, lz, side, halfHeadroom, side)) return true;
			double dx = px - afx, dz = pz - afz;
			double t = dev.microvoxel.MathCompat.clamp((dx * lx + dz * lz) / lxz2, 0, 1);
			double qy = afy + ly * t;
			double v = py - qy;
			if (v < 0) return false;
			double qx = afx + lx * t, qz = afz + lz * t;
			double s = 1 - t;
			double rrx = arx * s + brx * t, rry = ary * s + bry * t, rrz = arz * s + brz * t;
			double invR = 1 / Math.sqrt(rrx * rrx + rry * rry + rrz * rrz);
			double rx = rrx * invR, rz = rrz * invR;
			double hx = px - qx, hz = pz - qz;
			double r = hx * rx + hz * rz, f = hx * rz - hz * rx;
			double along = mix(aAlong, bAlong, t);
			double off = .28 * facet(along / 2.6, salt + 6);
			double w = mix(aWidth, bWidth, t) * (1 + .12 * facet(along / 1.3 + v / 1.1, salt + 7));
			double h = mix(aHeight, bHeight, t) + .22 * facet(along / 1.7 - r / 1.4, salt + 8);
			double across = Math.hypot(r - off, f) / w, up = (v - h / 2) / (h / 2);
			if (across > 1 || up > 1) return false;
			return Math.pow(across, 2.4) + Math.pow(Math.abs(up), up < 0 ? 4 : 2.2) <= 1;
		}
	}
	private SqueezePassage() { }

	private static double side(Section s) { return Math.max(s.width*1.12+.28,(BODY+CLEARANCE)*Math.sqrt(2)); }
	private static double top(Section s) { return Math.max(s.height+.22,HEADROOM); }
	/** Past the farthest the tube or the body's room reaches from the floor it is measured from. */
	private static double reach(Section a,Section b) {
		double w=Math.max(a.width,b.width)*1.12+.28,h=Math.max(a.height,b.height)+.22,c=BODY+CLEARANCE;
		return 1.01*Math.max(Math.hypot(w,h),Math.sqrt(2*c*c+HEADROOM*HEADROOM));
	}
	private static boolean outside(Point p,Section a,Section b,double reach) {
		return p.x()<Math.min(a.floor.x(),b.floor.x())-reach || p.x()>Math.max(a.floor.x(),b.floor.x())+reach
				|| p.y()<Math.min(a.floor.y(),b.floor.y())-reach || p.y()>Math.max(a.floor.y(),b.floor.y())+reach
				|| p.z()<Math.min(a.floor.z(),b.floor.z())-reach || p.z()>Math.max(a.floor.z(),b.floor.z())+reach;
	}

	/** The longest a passage winds for every block that it goes, which the drop it can make depends on. */
	static final double WINDING = 1.2;

	/**
	 * A passage from a floor at the surface down to one in a cave, or null if it cannot descend that far
	 * without a floor steeper than {@link #MAX_GRADIENT}.
	 */
	public static Plan connect(Point entrance, Point cave, long salt) {
		double dx=cave.x()-entrance.x(),dz=cave.z()-entrance.z(),distance=Math.hypot(dx,dz),drop=entrance.y()-cave.y();
		if(distance<4 || drop<0) return null;
		double ux=dx/distance,uz=dz/distance;
		// Meanders swing from side to side more often than not, each bend a few blocks out.
		int bends=Math.max(3,(int)Math.round(distance/6));
		double amplitude=Math.min(4.5,distance*.22);
		List<double[]> controls=new ArrayList<>();
		controls.add(new double[]{entrance.x(),entrance.z()});
		double sign=(salt&1)==0?1:-1;
		for(int i=1;i<bends;i++) {
			if(unit(CliffRelief.hash(i,1,0,salt))<.75) sign=-sign;
			double lateral=amplitude*(.65*sign*(.4+.6*unit(CliffRelief.hash(i,2,0,salt)))+.35*facet(i*.77,salt+1));
			double t=(i+.3*(unit(CliffRelief.hash(i,3,0,salt))-.5))/bends;
			controls.add(new double[]{entrance.x()+dx*t-uz*lateral,entrance.z()+dz*t+ux*lateral});
		}
		controls.add(new double[]{cave.x(),cave.z()});
		// The level path, finely, with how far along it each point is.
		List<double[]> path=new ArrayList<>();
		for(int segment=0;segment<controls.size()-1;segment++) {
			double[] p0=controls.get(Math.max(0,segment-1)),p1=controls.get(segment),p2=controls.get(segment+1),
					p3=controls.get(Math.min(controls.size()-1,segment+2));
			int steps=Math.max(1,(int)Math.ceil(Math.hypot(p2[0]-p1[0],p2[1]-p1[1])/.1));
			for(int j=0;j<steps;j++) {
				double t=j/(double)steps;
				path.add(new double[]{catmull(p0[0],p1[0],p2[0],p3[0],t),catmull(p0[1],p1[1],p2[1],p3[1],t),0});
			}
		}
		path.add(new double[]{cave.x(),cave.z(),0});
		for(int i=1;i<path.size();i++) path.get(i)[2]=path.get(i-1)[2]+Math.hypot(path.get(i)[0]-path.get(i-1)[0],path.get(i)[1]-path.get(i-1)[1]);
		double length=path.get(path.size()-1)[2];
		double[] slope=gradients(drop,length,salt);
		if(slope==null) return null;
		// Sections every half block along the level path, each with the floor so far descended.
		List<Section> sections=new ArrayList<>();
		int count=Math.max(2,(int)Math.ceil(length/STEP));
		int cursor=0;
		double along=0;
		Point previous=null;
		for(int i=0;i<=count;i++) {
			double s=length*i/count;
			while(cursor<path.size()-2 && path.get(cursor+1)[2]<s) cursor++;
			double[] p=path.get(cursor),n=path.get(cursor+1);
			double k=n[2]==p[2]?0:(s-p[2])/(n[2]-p[2]);
			Point floor=new Point(mix(p[0],n[0],k),entrance.y()-descent(slope,length,s),mix(p[1],n[1],k));
			double fx=n[0]-p[0],fz=n[1]-p[1],fl=Math.hypot(fx,fz);
			Point right=fl<1e-9 && !sections.isEmpty() ? sections.get(sections.size()-1).right : new Point(fz/fl,0,-fx/fl);
			if(previous!=null) along+=floor.subtract(previous).length();
			previous=floor;
			double size=facet(along/4.6,salt+3),shape=facet(along/3.2,salt+4);
			double width=dev.microvoxel.MathCompat.clamp(1.05+.75*size+.3*shape,.62,2.0),height=dev.microvoxel.MathCompat.clamp(1.85+1.2*size-.9*shape,1.0,3.4);
			// A hole in the ground one stoops into, and a mouth opening onto the cave.
			double fromEnd=length-s;
			if(s<3){width=Math.max(width,.85);height=Math.max(height,1.6);}
			if(fromEnd<2.5){width=Math.max(width,1.1);height=Math.max(height,2.2);}
			sections.add(new Section(floor,right,width,height,along));
		}
		return new Plan(entrance,cave,sections,salt);
	}

	/**
	 * How steeply each stretch of the floor descends, some nearly level crawls, some chutes: equal stretches of the
	 * level path, together descending the drop, none steeper than {@link #MAX_GRADIENT}. Null if they cannot.
	 */
	static double[] gradients(double drop,double length,long salt) {
		int stretches=Math.max(3,(int)Math.ceil(length/5));
		double each=length/stretches;
		if(drop>MAX_GRADIENT*length*.98) return null;
		double[] weight=new double[stretches],slope=new double[stretches];
		for(int i=0;i<stretches;i++) weight[i]=.15+1.7*Math.pow(unit(CliffRelief.hash(i,4,0,salt)),1.5);
		// The hole goes down into the ground, not along under the grass.
		weight[0]=Math.max(weight[0],1.2);
		boolean[] steepest=new boolean[stretches];
		// Those that would be too steep are as steep as can be, and the rest share what is left of the drop.
		for(boolean changed=true;changed;) {
			changed=false;
			double left=drop,weights=0;
			for(int i=0;i<stretches;i++) if(steepest[i]) left-=MAX_GRADIENT*each; else weights+=weight[i];
			for(int i=0;i<stretches;i++) {
				slope[i]=steepest[i]?MAX_GRADIENT:left*weight[i]/(weights*each);
				if(!steepest[i] && slope[i]>MAX_GRADIENT) { steepest[i]=true; changed=true; }
			}
		}
		return slope;
	}
	/** How far the floor has descended a distance along the level path. */
	static double descent(double[] slope,double length,double s) {
		double each=length/slope.length,total=0;
		for(int i=0;i<slope.length;i++) total+=slope[i]*dev.microvoxel.MathCompat.clamp(s-i*each,0,each);
		return total;
	}
	private static double catmull(double a,double b,double c,double d,double t) {
		return .5*(2*b+(c-a)*t+(2*a-5*b+4*c-d)*t*t+(3*b-a-3*c+d)*t*t*t);
	}
}
